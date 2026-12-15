// Native tests for the Rubylight extensions without connection state
// (moonlight-common-c/src/RubylightExt.c). Built for arm64 and run on the device by
// tools/native-test.sh.
#include <stdio.h>
#include <string.h>

#include "RubylightExt.h"

static int failures;
#define CHECK(cond) do { if (!(cond)) { printf("  FAIL %s:%d: %s\n", __func__, __LINE__, #cond); failures++; } } while (0)

// ---------------------------------------------------------------- a=x-rl-control

static void readsAndMergesEveryControlLine(void) {
    // Rubylight 7.8.5's DESCRIBE with default settings: the built-in line and the 3.0 line
    const char* sdp =
        "v=0\r\n"
        "a=x-ss-general.featureFlags:3\r\n"
        "a=x-rl-control:0x5530,0x5531,0x5532,0x5533,0x5534,0x5535,0x5536,0x5537,0x5538\r\n"
        "a=x-rl-video.hdrFormats:223\r\n"
        "a=x-rl-control:0x5539,0x553b,0x553d,0x553e,0x5543,0x5544,0x5545,0x5546,0x5549,0x554a\r\n"
        "m=audio 0 RTP/AVP 97\r\n";
    RL_CONTROL_LIST list;
    RlParseControlList(sdp, &list);
    CHECK(list.count == 19);
    CHECK(RlControlListHas(&list, 0x5530));
    CHECK(RlControlListHas(&list, 0x5538));
    CHECK(RlControlListHas(&list, 0x5539));
    CHECK(RlControlListHas(&list, 0x554a));
    CHECK(!RlControlListHas(&list, 0x553a));
    CHECK(!RlControlListHas(&list, 0x5502));
}

static void otherHostsListNothing(void) {
    // ClueHost / Vibepollo: captureTiming, no Rubylight line
    const char* sdp =
        "v=0\r\n"
        "a=x-ss-general.featureFlags:3\r\n"
        "a=x-ss-video.captureTiming:1\r\n";
    RL_CONTROL_LIST list;
    list.count = 7; // stale value from an earlier stream
    RlParseControlList(sdp, &list);
    CHECK(list.count == 0);
    CHECK(!RlControlListHas(&list, 0x5530));
    RlParseControlList(NULL, &list);
    CHECK(list.count == 0);
    RlParseControlList("", &list);
    CHECK(list.count == 0);
}

static void toleratesUnusualSpellings(void) {
    // LF only, upper case, no 0x, blanks around ids, a trailing comma, end of payload without EOL
    const char* sdp =
        "a=x-rl-control: 0x5530 , 0X5538,5539,\n"
        "a=x-rl-control:0xABCD";
    RL_CONTROL_LIST list;
    RlParseControlList(sdp, &list);
    CHECK(list.count == 4);
    CHECK(RlControlListHas(&list, 0x5530));
    CHECK(RlControlListHas(&list, 0x5538));
    CHECK(RlControlListHas(&list, 0x5539));
    CHECK(RlControlListHas(&list, 0xabcd));
}

static void skipsJunkAndDuplicates(void) {
    const char* sdp =
        "a=x-rl-control:0x5530,zz,0x12345,0x55 30,,0x5530,0x\r\n"
        // not at the start of a line: an attribute of something else
        "a=foo a=x-rl-control:0x1111\r\n"
        "a=x-rl-controls:0x2222\r\n";
    RL_CONTROL_LIST list;
    RlParseControlList(sdp, &list);
    CHECK(list.count == 1);
    CHECK(RlControlListHas(&list, 0x5530));
    CHECK(!RlControlListHas(&list, 0x1111));
    CHECK(!RlControlListHas(&list, 0x2222));
}

static void stopsAtCapacity(void) {
    char sdp[2048] = "a=x-rl-control:";
    for (int i = 0; i < RL_MAX_CONTROL_IDS + 10; i++) {
        char id[16];
        snprintf(id, sizeof(id), "%s0x%04x", i ? "," : "", 0x5500 + i);
        strcat(sdp, id);
    }
    strcat(sdp, "\r\n");
    RL_CONTROL_LIST list;
    RlParseControlList(sdp, &list);
    CHECK(list.count == RL_MAX_CONTROL_IDS);
    CHECK(RlControlListHas(&list, 0x5500));
    CHECK(!RlControlListHas(&list, 0x5500 + RL_MAX_CONTROL_IDS));
}

// ---------------------------------------------------------------- a=x-rl-video.hdrFormats

static void readsTheOfferedHdrFormats(void) {
    // HEVC and AV1 Main10 with hlg and dolby_vision on: PQ|HLG|DV81|DV84|DV101 and the
    // DV 8.1 full-range offer flag (64)
    const char* sdp =
        "v=0\r\n"
        "a=x-rl-control:0x5530,0x5531\r\n"
        "a=x-rl-video.hdrFormats:95\r\n"
        "m=audio 0 RTP/AVP 97\r\n";
    CHECK(RlParseHdrFormats(sdp) == 95);
    CHECK(RlParseHdrFormats("a=x-rl-video.hdrFormats:223") == 223);
}

static void otherHostsOfferNoHdrFormat(void) {
    CHECK(RlParseHdrFormats(NULL) == 0);
    CHECK(RlParseHdrFormats("v=0\r\na=x-ss-video.captureTiming:1\r\n") == 0);
    // Not at the start of a line, not a number, out of range
    CHECK(RlParseHdrFormats("a=foo a=x-rl-video.hdrFormats:4\r\n") == 0);
    CHECK(RlParseHdrFormats("a=x-rl-video.hdrFormats:abc\r\n") == 0);
    CHECK(RlParseHdrFormats("a=x-rl-video.hdrFormats:256\r\n") == 0);
    CHECK(RlParseHdrFormats("a=x-rl-video.hdrFormats:4x\r\n") == 0);
}

static void choosesOnlyWhatTheStreamCanCarry(void) {
    const uint8_t all = RL_HDR_ALL | RL_HDR_OFFER_FLAGS;
    // Nothing wanted: nothing asked for, whatever the host offers (the default)
    CHECK(RlChooseHdrFormat(0, all, true, true, false) == 0);
    // Dolby Vision profile 8 on HEVC Main10
    CHECK(RlChooseHdrFormat(RL_HDR_DV_81, all, true, true, false) == RL_HDR_DV_81);
    CHECK(RlChooseHdrFormat(RL_HDR_DV_84, all, true, true, false) == RL_HDR_DV_84);
    // ... but not on AV1, H.264 or an 8-bit stream
    CHECK(RlChooseHdrFormat(RL_HDR_DV_81, all, true, false, true) == 0);
    CHECK(RlChooseHdrFormat(RL_HDR_DV_81, all, true, false, false) == 0);
    CHECK(RlChooseHdrFormat(RL_HDR_DV_81, all, false, true, false) == 0);
    // Profile 10 needs AV1
    CHECK(RlChooseHdrFormat(RL_HDR_DV_101, all, true, false, true) == RL_HDR_DV_101);
    CHECK(RlChooseHdrFormat(RL_HDR_DV_101, all, true, true, false) == 0);
    // HLG on HEVC or AV1
    CHECK(RlChooseHdrFormat(RL_HDR_HLG, all, true, true, false) == RL_HDR_HLG);
    CHECK(RlChooseHdrFormat(RL_HDR_HLG, all, true, false, true) == RL_HDR_HLG);
    CHECK(RlChooseHdrFormat(RL_HDR_HLG, all, true, false, false) == 0);
    // Not offered by this stream
    CHECK(RlChooseHdrFormat(RL_HDR_DV_81, RL_HDR_PQ | RL_HDR_HLG, true, true, false) == 0);
    CHECK(RlChooseHdrFormat(RL_HDR_HLG, 0, true, true, false) == 0);
    // Never PQ (that is plain HDR), an offer flag, or more than one bit
    CHECK(RlChooseHdrFormat(RL_HDR_PQ, all, true, true, false) == 0);
    CHECK(RlChooseHdrFormat(0x40, all, true, true, false) == 0);
    CHECK(RlChooseHdrFormat(0x80, all, true, true, false) == 0);
    CHECK(RlChooseHdrFormat(RL_HDR_DV_81 | RL_HDR_HLG, all, true, true, false) == 0);
}

int main(void) {
    readsAndMergesEveryControlLine();
    otherHostsListNothing();
    toleratesUnusualSpellings();
    skipsJunkAndDuplicates();
    stopsAtCapacity();
    readsTheOfferedHdrFormats();
    otherHostsOfferNoHdrFormat();
    choosesOnlyWhatTheStreamCanCarry();
    printf("clue_rubylight_tests: %s (%d failures)\n", failures ? "FAILED" : "passed", failures);
    return failures ? 1 : 0;
}
