// Native tests for the client microphone stream's negotiation and framing
// (moonlight-common-c/src/ClueMicWire.c). Built for arm64 and run on the device by
// tools/native-test.sh. The expected bytes follow docs/microphone.md in RamazanKara/Rubylight.
#include <stdio.h>
#include <string.h>

#include "ClueMicWire.h"

static int failures;
#define CHECK(cond) do { if (!(cond)) { printf("  FAIL %s:%d: %s\n", __func__, __LINE__, #cond); failures++; } } while (0)

// ---------------------------------------------------------------- DESCRIBE

// The tail of a Rubylight DESCRIBE answer with "Use the device microphone" on
static const char* RUBYLIGHT_SDP =
    "v=0\r\n"
    "a=x-ss-general.featureFlags:3\r\n"
    "a=x-ss-general.encryptionSupported:15\r\n"
    "a=x-ss-general.encryptionRequested:9\r\n"
    "m=video 47998 RTP/AVP 96\r\n"
    "a=rtpmap:96 H265/90000\r\n"
    "m=audio 48000 RTP/AVP 97\r\n"
    "a=fmtp:97 surround-params=21101\r\n"
    "a=x-rl-control:0x5530,0x5538\r\n"
    "m=audio 48001 RTP/AVP 96\r\n"
    "a=rtpmap:96 opus/48000/1\r\n"
    "a=fmtp:96 minptime=10;useinbandfec=1\r\n";

static void rubylightOffersTheMicrophone(void) {
    CHECK(ClueMicHostOffers(RUBYLIGHT_SDP, 15));
    // The host offers the stream to stereo-capable clients the same way
    CHECK(ClueMicHostOffers("v=0\r\na=rtpmap:96 opus/48000/2\r\n", 8));
}

static void noOfferWithoutMicrophoneEncryption(void) {
    // Hosts never take the microphone in the clear
    CHECK(!ClueMicHostOffers(RUBYLIGHT_SDP, 7));
    CHECK(!ClueMicHostOffers(RUBYLIGHT_SDP, 0));
}

static void otherHostsOfferNothing(void) {
    // ClueHost / Sunshine: game audio and video only
    const char* sdp =
        "v=0\r\n"
        "a=x-ss-general.encryptionSupported:7\r\n"
        "a=x-ss-video.captureTiming:1\r\n"
        "m=video 47998 RTP/AVP 96\r\n"
        "a=rtpmap:96 H264/90000\r\n"
        "m=audio 48000 RTP/AVP 97\r\n"
        "a=fmtp:97 surround-params=21101\r\n";
    CHECK(!ClueMicHostOffers(sdp, 15));
    CHECK(!ClueMicHostOffers(NULL, 15));
    CHECK(!ClueMicHostOffers("", 15));
}

static void onlyAtTheStartOfALine(void) {
    CHECK(!ClueMicHostOffers("v=0\r\nx-note=a=rtpmap:96 opus/48000/1\r\n", 8));
    CHECK(ClueMicHostOffers("a=rtpmap:96 opus/48000/1\r\n", 8));
}

// ---------------------------------------------------------------- SETUP

static void framingHeader(void) {
    CHECK(ClueMicOffersSinglePkcs7("1"));
    CHECK(ClueMicOffersSinglePkcs7(" 1 "));
    CHECK(ClueMicOffersSinglePkcs7("1\r\n"));
    CHECK(!ClueMicOffersSinglePkcs7(NULL));
    CHECK(!ClueMicOffersSinglePkcs7(""));
    CHECK(!ClueMicOffersSinglePkcs7("0"));
    CHECK(!ClueMicOffersSinglePkcs7("2"));
    CHECK(!ClueMicOffersSinglePkcs7("10"));
    CHECK(!ClueMicOffersSinglePkcs7("pkcs7"));
}

// ---------------------------------------------------------------- packets

static void headerIsLittleEndian(void) {
    uint8_t out[CLUE_MIC_HEADER_BYTES];
    const uint8_t expected[CLUE_MIC_HEADER_BYTES] = {
        0x00, 0x61,             // flags, type (Opus)
        0x34, 0x12,             // sequence 0x1234
        0xDD, 0xCC, 0xBB, 0xAA, // timestamp 0xAABBCCDD
        0x78, 0x56, 0x34, 0x12, // magic 0x12345678
    };
    ClueMicWriteHeader(out, 0x1234, 0xAABBCCDDu);
    CHECK(memcmp(out, expected, sizeof(expected)) == 0);
}

static void ivIsTheBigEndianSumOfKeyIdAndSequence(void) {
    uint8_t iv[16];
    const uint8_t expected[16] = { 0x01, 0x02, 0x04, 0x03 };
    ClueMicIv(iv, 0x01020304u, 0xFF);
    CHECK(memcmp(iv, expected, sizeof(expected)) == 0);

    // The sum wraps at 32 bits
    const uint8_t wrapped[16] = { 0x00, 0x00, 0x00, 0x01 };
    ClueMicIv(iv, 0xFFFFFFFFu, 2);
    CHECK(memcmp(iv, wrapped, sizeof(wrapped)) == 0);
}

static void legacyPaddingFillsTheLastBlock(void) {
    uint8_t buf[64];

    memset(buf, 0xEE, sizeof(buf));
    CHECK(ClueMicPadToBlock(buf, 13) == 16);
    CHECK(buf[12] == 0xEE && buf[13] == 3 && buf[14] == 3 && buf[15] == 3);

    // Whole blocks get no inner padding (the cipher adds its full block)
    memset(buf, 0xEE, sizeof(buf));
    CHECK(ClueMicPadToBlock(buf, 32) == 32);
    CHECK(buf[32] == 0xEE);

    memset(buf, 0xEE, sizeof(buf));
    CHECK(ClueMicPadToBlock(buf, 17) == 32);
    CHECK(buf[17] == 15 && buf[31] == 15);
}

static void largestPacketFitsADatagram(void) {
    // Worst case: 15 bytes of inner padding and a full outer block
    int padded = CLUE_MIC_MAX_OPUS_BYTES + 15;
    int cipher = (padded / 16 + 1) * 16;
    CHECK(CLUE_MIC_HEADER_BYTES + cipher <= CLUE_MIC_MAX_DATAGRAM);
}

int main(void) {
    rubylightOffersTheMicrophone();
    noOfferWithoutMicrophoneEncryption();
    otherHostsOfferNothing();
    onlyAtTheStartOfALine();
    framingHeader();
    headerIsLittleEndian();
    ivIsTheBigEndianSumOfKeyIdAndSequence();
    legacyPaddingFillsTheLastBlock();
    largestPacketFitsADatagram();

    if (failures == 0) {
        printf("clue_mic_tests: all passed\n");
        return 0;
    }
    printf("clue_mic_tests: %d failed\n", failures);
    return 1;
}
