// GPU-local VBC2 -> Clue front buffer. Only the setup and the last checksum
// touch a full picture on the CPU. The decode thread owns both APIs.
#include <jni.h>
#include <android/log.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl31.h>
#include <arpa/inet.h>
#include <sys/socket.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <unistd.h>
#include <atomic>
#include <memory>
#include "cast.hpp"
#include "latency.hpp"
#include "stream.hpp"

namespace {
using namespace cast;
#define INFO(...) __android_log_print(ANDROID_LOG_INFO,"ClueVBC2",__VA_ARGS__)
std::atomic<bool> cancelled{};
struct Socket {
    int fd;
    explicit Socket(int value):fd(value){if(fd<0)throw std::runtime_error("Open socket");}
    Socket(const Socket&)=delete;
    ~Socket(){close(fd);}
    void ready(int event,int64_t deadline){
        pollfd q{fd,short(event),0};
        while(!cancelled && now()<deadline){
            int n=poll(&q,1,100);
            if(n>0 && (q.revents&event))return;
            if(n<0 && errno==EINTR)continue;
            if(n)break;
        }
        throw std::runtime_error("Session cancelled, disconnected or timed out");
    }
    void read(void* data,size_t size){
        auto p=static_cast<uint8_t*>(data);
        auto deadline=now()+3500000000LL;
        while(size){
            auto n=recv(fd,p,size,MSG_DONTWAIT);
            if(n<0 && (errno==EAGAIN||errno==EINTR)){ready(POLLIN,deadline);continue;}
            if(n<=0||cancelled)throw std::runtime_error("Stream closed");
            p+=n;size-=n;
        }
    }
    template<class T> void sendValue(const T& obj){
        auto p=reinterpret_cast<const uint8_t*>(&obj);
        size_t size=sizeof obj;
        auto deadline=now()+500000000;
        while(size){
            auto n=send(fd,p,size,MSG_NOSIGNAL|MSG_DONTWAIT);
            if(n<0 && (errno==EAGAIN||errno==EINTR)){ready(POLLOUT,deadline);continue;}
            if(n<=0||cancelled)throw std::runtime_error("Ack failed");
            p+=n;size-=n;
        }
    }
    void sync(){
        for(int i=0;i<probes;i++){
            Probe p{};
            read(&p.sent,sizeof p.sent);
            p.received=now();
            p.reply=now();
            sendValue(p);
        }
    }
};

GLuint shader(GLenum type,const char* code){
    GLuint sh=glCreateShader(type);
    glShaderSource(sh,1,&code,nullptr);
    glCompileShader(sh);
    GLint ok=0;
    glGetShaderiv(sh,GL_COMPILE_STATUS,&ok);
    if(!ok){
        char log[1024]{};
        glGetShaderInfoLog(sh,sizeof log,nullptr,log);
        throw std::runtime_error(log);
    }
    return sh;
}

struct Picture {
    AHardwareBuffer* ahb[2]{};
    GLuint storage[2]{},program{};
    ~Picture(){
        if(program)glDeleteProgram(program);
        glDeleteBuffers(2,storage);
        for(auto b:ahb)if(b)AHardwareBuffer_release(b);
    }
    void init(const vbc2::Profile& cfg=vbc2::Profile{}){
        GLint viewport[4]{};
        glGetIntegerv(GL_VIEWPORT,viewport);
        INFO("GL %s window=%dx%d",glGetString(GL_RENDERER),viewport[2],viewport[3]);
        if(viewport[2]<=0||viewport[3]<=0)throw std::runtime_error("Empty video surface");
        using External=void(*)(GLenum,GLintptr,GLsizeiptr,EGLClientBuffer,GLbitfield);
        auto shared=reinterpret_cast<External>(eglGetProcAddress("glBufferStorageExternalEXT"));
        auto native=reinterpret_cast<PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC>(
            eglGetProcAddress("eglGetNativeClientBufferANDROID"));
        if(!shared||!native)throw std::runtime_error("Missing external buffer extensions");
        AHardwareBuffer_Desc desc{};
        desc.width=(cfg.rawSize()+4095)&~4095u;desc.height=1;desc.layers=1;
        desc.format=AHARDWAREBUFFER_FORMAT_BLOB;
        desc.usage=AHARDWAREBUFFER_USAGE_GPU_DATA_BUFFER;
        glGenBuffers(2,storage);
        for(int i=0;i<2;i++){
            if(AHardwareBuffer_allocate(&desc,&ahb[i])!=0)throw std::runtime_error("Allocate shared storage");
            glBindBuffer(GL_SHADER_STORAGE_BUFFER,storage[i]);
            shared(GL_SHADER_STORAGE_BUFFER,0,cfg.rawSize(),native(ahb[i]),0);
        }
        if(glGetError()!=GL_NO_ERROR)throw std::runtime_error("GL external storage unavailable");
        program=glCreateProgram();
        GLuint vs=shader(GL_VERTEX_SHADER,R"(#version 310 es
void main(){
    vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);
    gl_Position=vec4(p*2.0-1.0,0.0,1.0);
})");
        GLuint fs=shader(GL_FRAGMENT_SHADER,R"(#version 310 es
precision highp float;
precision highp int;
layout(std430,binding=0) readonly buffer I420 {uint data[];};
layout(location=0) out vec4 rgb;
uniform ivec2 visible;
uniform vec2 scale;
uniform int pitch, plane;
vec2 chroma(ivec2 p){
    int offset=plane+(pitch/2)*p.y+(p.x>>2);
    int shift=(p.x&3)*8;
    return vec2((data[offset]>>shift)&255u,(data[offset+plane/4]>>shift)&255u);
}
vec2 reconstruct(ivec2 p){
    // The encoder averages 2x2 RGB samples. Their center is a quarter chroma
    // sample away on each axis. Interpolate here, never in the prediction buffer.
    ivec2 a=p>>1;
    ivec2 b=clamp(a+(p&1)*2-1,ivec2(0),visible/2-1);
    vec2 center=chroma(a);
    vec2 x=chroma(ivec2(b.x,a.y)),y=chroma(ivec2(a.x,b.y)),xy=chroma(b);
    vec2 filtered=(9.0*center+3.0*(x+y)+xy)*(1.0/16.0);
    // Avoid spreading high-contrast UI colors across sharp edges.
    vec2 delta=max(max(abs(x-center),abs(y-center)),abs(xy-center));
    return mix(filtered,center,smoothstep(12.0,32.0,max(delta.x,delta.y)));
}
void main(){
    ivec2 p=min(ivec2(gl_FragCoord.xy*scale),visible-1);
    p.y=visible.y-1-p.y;
    uint y=data[pitch*p.y+(p.x>>2)]>>((p.x&3)*8);
    float l=(float(y&255u)-16.0)/219.0;
    vec2 c=(reconstruct(p)-128.0)/224.0;
    rgb=vec4(l+1.5748*c.y,l-0.187324*c.x-0.468124*c.y,l+1.8556*c.x,1.0);
})");
        glAttachShader(program,vs);glAttachShader(program,fs);
        glLinkProgram(program);
        glDeleteShader(vs);glDeleteShader(fs);
        GLint ok=0;glGetProgramiv(program,GL_LINK_STATUS,&ok);
        if(!ok)throw std::runtime_error("GL link failed");
        glUseProgram(program);
        glUniform2i(glGetUniformLocation(program,"visible"),cfg.width,cfg.height);
        glUniform2f(glGetUniformLocation(program,"scale"),float(cfg.width)/viewport[2],float(cfg.height)/viewport[3]);
        glUniform1i(glGetUniformLocation(program,"pitch"),cfg.stride/4);
        glUniform1i(glGetUniformLocation(program,"plane"),cfg.area()/4);
    }
    void draw(Ack& a){
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);
        glDrawArrays(GL_TRIANGLES,0,3);
        GLsync sync=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
        glFlush();
        a.submitted=now();
        if(!sync||glGetError()!=GL_NO_ERROR)throw std::runtime_error("GL draw failed");
        auto result=glClientWaitSync(sync,0,50000000);
        a.completed=now();
        glDeleteSync(sync);
        if(result!=GL_ALREADY_SIGNALED && result!=GL_CONDITION_SATISFIED)
            throw std::runtime_error("Missed GPU fence, refusing to overwrite shared buffer");
    }
};
void receive(JNIEnv* env,const char* path,const char* host,const char* ticket,int port,jobject trace){
    DecodeThread thread;
    cpu_set_t allowedCpus{};
    sched_getaffinity(0,sizeof(allowedCpus),&allowedCpus);
    INFO("thread cpu=%d allowed=%d",sched_getcpu(),CPU_COUNT(&allowedCpus));
    Picture pic;
    pic.init();
    Engine vk;
    vk.openFront(path,pic.ahb[0],pic.ahb[1]);
    Decoder decoder(vk);
    std::vector<uint8_t> payload(intraCapacity),last(rawSize);
    jmethodID record=env->GetMethodID(env->GetObjectClass(trace),"record","(JJJJ)V");
    if(!record)throw std::runtime_error("Missing Clue trace recorder");
    Socket listener(socket(AF_INET,SOCK_STREAM,0));
    sockaddr_in addr{},peer{};
    addr.sin_family=AF_INET;addr.sin_port=htons(port);
    in_addr allowed{};
    if(inet_pton(AF_INET,host,&allowed)!=1)throw std::runtime_error("Missing host address");
    if(allowed.s_addr==htonl(INADDR_LOOPBACK))addr.sin_addr=allowed;
    int on=1;
    setsockopt(listener.fd,SOL_SOCKET,SO_REUSEADDR,&on,sizeof on);
    if(bind(listener.fd,(sockaddr*)&addr,sizeof addr)||listen(listener.fd,1))throw std::runtime_error("Bind");
    INFO("ready port=%d profile=CCL2",port);
    listener.ready(POLLIN,30000000000LL+now());
    socklen_t len=sizeof peer;
    Socket wire(accept(listener.fd,(sockaddr*)&peer,&len));
    if(peer.sin_addr.s_addr!=allowed.s_addr)throw std::runtime_error("Unexpected peer");
    setsockopt(wire.fd,IPPROTO_TCP,TCP_NODELAY,&on,sizeof on);
    Hello h{};
    wire.read(&h,sizeof h);
    if(h.version!=profile||h.width!=width||h.height!=height||h.fps!=vibe::fps||
       !h.count||h.count>maxSeconds*vibe::fps||std::strlen(ticket)!=32||std::memcmp(ticket,h.ticket,32))
        throw std::runtime_error("Rejected session");
    wire.sendValue(profile);
    wire.sync();
    INFO("stream frames=%u",h.count);
    for(uint32_t i=0;i<h.count;i++){
        Header head{};
        wire.read(&head,sizeof head);
        checkHeader(head,i);
        wire.read(payload.data(),head.bytes);
        Ack a{i,now()};
        decoder.receive({head,Data(payload.data(),head.bytes)});
        a.decoded=now();
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER,0,pic.storage[vk.planarIndex()]);
        pic.draw(a);
        wire.sendValue(a);
        env->CallVoidMethod(trace,record,a.decoded,a.decoded,a.submitted,a.completed);
        if(env->ExceptionCheck())return;
    }
    wire.sync();
    vk.download(last);
    wire.sendValue(digest(last));
    INFO("presented=%u",h.count);
}
struct Utf {
    JNIEnv* env;
    jstring s;
    const char* text;
    Utf(JNIEnv* e,jstring str):env(e),s(str),text(e->GetStringUTFChars(str,nullptr)){}
    ~Utf(){if(text)env->ReleaseStringUTFChars(s,text);}
};
}

extern "C" JNIEXPORT void JNICALL Java_com_clue_video_Vbc2Activity_play(
        JNIEnv* env,jclass,jstring shaders,jstring host,jstring ticket,jint port,jobject trace){
    try{
        cancelled=false;
        Utf path(env,shaders),ip(env,host),key(env,ticket);
        if(path.text && ip.text && key.text)receive(env,path.text,ip.text,key.text,port,trace);
    }catch(const std::exception& e){
        if(!env->ExceptionCheck())env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),e.what());
    }
}
extern "C" JNIEXPORT void JNICALL Java_com_clue_video_Vbc2Activity_stopNative(JNIEnv*,jclass){
    cancelled=true;
}

namespace {
// One instance lives on the EGL owner thread. Never accept a delta after
// loss until an independent picture has re-established the reference.
struct GameReceiver {
    Picture pic;
    Engine vk;
    vbc2::StreamDecoder decoder;
    std::vector<uint8_t> payload = std::vector<uint8_t>(intraCapacity);

    GameReceiver(const char* dir,const vbc2::Profile& cfg):vk(cfg),decoder(vk) {
        pic.init(cfg);
        vk.openFront(dir,pic.ahb[0],pic.ahb[1]);
    }

    jlong submit(JNIEnv* env,jbyteArray data,jint size) {
        Header h{};
        if(size < int(sizeof h) || size > int(sizeof h + intraCapacity) ||
           size > env->GetArrayLength(data)) return 0;
        env->GetByteArrayRegion(data,0,sizeof h,reinterpret_cast<jbyte*>(&h));
        if(h.bytes!=size-sizeof h) return 0;
        env->GetByteArrayRegion(data,sizeof h,h.bytes,reinterpret_cast<jbyte*>(payload.data()));
        try {
            decoder.receive({h,Data(payload.data(),h.bytes)});
        } catch(const std::exception&) {
            // The renderer requests a fresh reference on the next packet.
            return 0;
        }
        return now();
    }

    // Called on the same thread after decoding the latest available record.
    // Never let the next Vulkan decode reuse storage until the GL fence signals.
    void draw() {
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER,0,pic.storage[vk.planarIndex()]);
        Ack ack{};
        pic.draw(ack);
    }
};
}

extern "C" JNIEXPORT jlong JNICALL Java_com_clue_video_VibeRenderer_open(
        JNIEnv* env,jclass,jstring dir,jint w,jint h,jint fps,jint kbps) {
    try {
        Utf path(env,dir);
        if(path.text) return reinterpret_cast<jlong>(new GameReceiver(path.text,vbc2::Profile::make(w,h,fps,kbps)));
    } catch(const std::exception& e) { INFO("Open failed: %s",e.what()); }
    return 0;
}

extern "C" JNIEXPORT jlong JNICALL Java_com_clue_video_VibeRenderer_decode(
        JNIEnv* env,jclass,jlong handle,jbyteArray data,jint length) {
    try {
        return reinterpret_cast<GameReceiver*>(handle)->submit(env,data,length);
    } catch(const std::exception& e) {
        if(!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),e.what());
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL Java_com_clue_video_VibeRenderer_drawLatest(
        JNIEnv* env,jclass,jlong handle) {
    try {
        reinterpret_cast<GameReceiver*>(handle)->draw();
    } catch(const std::exception& e) {
        if(!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),e.what());
    }
}

extern "C" JNIEXPORT void JNICALL Java_com_clue_video_VibeRenderer_close(
        JNIEnv*,jclass,jlong handle) {
    delete reinterpret_cast<GameReceiver*>(handle);
}
