// Import once during setup. The texture keeps a reference to the image storage.
#include <android/hardware_buffer_jni.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>

JNIEXPORT jboolean JNICALL
Java_com_clue_video_LinearFrontBuffer_bindTexture(JNIEnv *env, jclass klass, jobject buffer) {
    PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC getBuffer =
        (PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC)eglGetProcAddress("eglGetNativeClientBufferANDROID");
    PFNEGLCREATEIMAGEKHRPROC createImage =
        (PFNEGLCREATEIMAGEKHRPROC)eglGetProcAddress("eglCreateImageKHR");
    PFNEGLDESTROYIMAGEKHRPROC destroyImage =
        (PFNEGLDESTROYIMAGEKHRPROC)eglGetProcAddress("eglDestroyImageKHR");
    PFNGLEGLIMAGETARGETTEXTURE2DOESPROC bind =
        (PFNGLEGLIMAGETARGETTEXTURE2DOESPROC)eglGetProcAddress("glEGLImageTargetTexture2DOES");
    if (!getBuffer || !createImage || !destroyImage || !bind) return JNI_FALSE;
    EGLDisplay display = eglGetCurrentDisplay();
    AHardwareBuffer *hardware = AHardwareBuffer_fromHardwareBuffer(env, buffer);
    if (!hardware || display == EGL_NO_DISPLAY) return JNI_FALSE;
    EGLClientBuffer client = getBuffer(hardware);
    if (!client) return JNI_FALSE;
    EGLImageKHR image = createImage(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, client, NULL);
    if (image == EGL_NO_IMAGE_KHR) return JNI_FALSE;
    bind(GL_TEXTURE_2D, image);
    return destroyImage(display, image) ? JNI_TRUE : JNI_FALSE;
}
