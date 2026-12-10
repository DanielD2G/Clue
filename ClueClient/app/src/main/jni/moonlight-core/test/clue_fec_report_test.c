// Native tests for Rubylight's FEC loss report, 0x5539 (moonlight-common-c/src/RlFecReport.c).
// Built for arm64 and run on the device by tools/native-test.sh.
//
// The block-accounting cases follow the_tally_counts_what_it_could_see_and_blocks_that_never_came
// in Rubylight's client/protocol/core/src/fec_report/tests.rs,
// https://github.com/RamazanKara/Rubylight
// Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
// Modified for Clue: translated from Rust to C, plus tests for Clue's runtime split.
#include <stdio.h>
#include <string.h>

#include "RlFecReport.h"

static int failures;
#define CHECK(cond) do { if (!(cond)) { printf("  FAIL %s:%d: %s\n", __func__, __LINE__, #cond); failures++; } } while (0)

static RL_FEC_BLOCK block(uint32_t frame, uint32_t data, uint32_t parity, uint32_t arrived, uint32_t missing, bool lost) {
    RL_FEC_BLOCK b;
    memset(&b, 0, sizeof(b));
    b.frame = frame;
    b.blockIndex = 0;
    b.blockCount = 1;
    b.dataShards = data;
    b.parityShards = parity;
    b.arrivedShards = arrived;
    b.missingShards = missing;
    b.unrecovered = lost;
    return b;
}

static RL_FEC_SEQUENCE seq;

// Counts one block on the shared sequence and checks the result against (d, p, m, u).
static bool counted(RL_FEC_BLOCK b, uint32_t d, uint32_t p, uint32_t m, uint32_t u) {
    RL_FEC_COUNTS c = { 0 };
    RlFecTallyBlock(&seq, &b, &c);
    if (c.missingShards > c.dataShards + c.parityShards) {
        return false;
    }
    if (c.dataShards != d || c.parityShards != p || c.missingShards != m || c.unrecoveredBlocks != u) {
        printf("  got (%u, %u, %u, %u) want (%u, %u, %u, %u)\n",
               c.dataShards, c.parityShards, c.missingShards, c.unrecoveredBlocks, d, p, m, u);
        return false;
    }
    return true;
}

static void countsWhatItCouldSeeAndBlocksThatNeverCame(void) {
    memset(&seq, 0, sizeof(seq));
    // Complete before its parity arrived: the parity in flight is neither sent nor lost
    CHECK(counted(block(1, 10, 4, 10, 0, false), 10, 0, 0, 0));
    // One hole before the last arrival, two parity shards still on the way
    CHECK(counted(block(2, 10, 4, 11, 1, false), 10, 2, 1, 0));
    // Given up: every shard of the block was due
    CHECK(counted(block(3, 10, 4, 7, 2, true), 10, 4, 7, 1));
    // Frames 4 and 5 never arrived: lost whole, the size of the next one
    CHECK(counted(block(6, 10, 4, 10, 0, false), 10 + 20, 8, 28, 2));

    // Block 1 of frame 7 never arrived
    RL_FEC_BLOCK first = block(7, 4, 1, 5, 0, false);
    first.blockCount = 3;
    CHECK(counted(first, 4, 1, 0, 0));
    RL_FEC_BLOCK third = first;
    third.blockIndex = 2;
    CHECK(counted(third, 8, 2, 5, 1));
    CHECK(counted(block(8, 10, 4, 10, 0, false), 10, 0, 0, 0));

    // The rest of a frame after a completed block never came; after a given-up block the
    // queue drops it, so it does not count
    RL_FEC_BLOCK two9 = block(9, 4, 1, 5, 0, false);
    two9.blockCount = 2;
    CHECK(counted(two9, 4, 1, 0, 0));
    CHECK(counted(block(10, 10, 4, 10, 0, false), 14, 1, 5, 1));
    RL_FEC_BLOCK two11 = block(11, 4, 1, 0, 0, true);
    two11.blockCount = 2;
    CHECK(counted(two11, 4, 1, 5, 1));
    CHECK(counted(block(12, 10, 4, 10, 0, false), 10, 0, 0, 0));

    // A jump past the skip limit or a step back counts nothing extra
    uint32_t far = 12 + RL_FEC_MAX_SKIPPED_FRAMES + 2;
    CHECK(counted(block(far, 10, 4, 10, 0, false), 10, 0, 0, 0));
    CHECK(counted(block(far - 5, 10, 4, 10, 0, false), 10, 0, 0, 0));
    // The longest gap that counts
    uint32_t gap = far - 5 + RL_FEC_MAX_SKIPPED_FRAMES + 1;
    CHECK(counted(block(gap, 10, 4, 10, 0, false),
                  10 + 10 * RL_FEC_MAX_SKIPPED_FRAMES, 4 * RL_FEC_MAX_SKIPPED_FRAMES,
                  14 * RL_FEC_MAX_SKIPPED_FRAMES, RL_FEC_MAX_SKIPPED_FRAMES));

    // Frame numbers wrap
    memset(&seq, 0, sizeof(seq));
    CHECK(counted(block(UINT32_MAX, 10, 4, 14, 0, false), 10, 4, 0, 0));
    CHECK(counted(block(1, 10, 4, 14, 0, false), 20, 8, 14, 1));
}

static void encodesTheWireForm(void) {
    RL_FEC_REPORT r = { 0x01020304, 1000, 200, 7, 2, 1000 };
    uint8_t wire[RL_FEC_REPORT_BYTES];
    memset(wire, 0xAA, sizeof(wire));
    RlFecEncodeReport(&r, wire);
    const uint8_t want[RL_FEC_REPORT_BYTES] = {
        1, 0, 0, 0,
        0x04, 0x03, 0x02, 0x01,
        0xE8, 0x03, 0, 0,
        0xC8, 0, 0, 0,
        7, 0, 0, 0,
        2, 0,
        0xE8, 0x03,
    };
    CHECK(memcmp(wire, want, sizeof(want)) == 0);
    CHECK(RL_FEC_REPORT_MESSAGE_TYPE == 0x5539);
}

static void dueOnceASecondOrEarlyAfterLoss(void) {
    CHECK(!RlFecReportDue(999, 0));
    CHECK(RlFecReportDue(1000, 0));
    CHECK(!RlFecReportDue(249, 1));
    CHECK(RlFecReportDue(250, 1));
}

static void noteClean(uint32_t frame, uint64_t now) {
    RL_FEC_BLOCK b = block(frame, 10, 2, 10, 0, false);
    RlFecReportNoteBlock(&seq, &b, now);
}

static void runtimeReportsOnceASecondFromTheFirstBlock(void) {
    RL_FEC_REPORT r;
    memset(&seq, 0, sizeof(seq));
    RlFecReportReset();
    RlFecReportSetEnabled(true);

    CHECK(!RlFecReportTake(5000, &r)); // nothing yet: no video block
    noteClean(1, 10000);
    noteClean(2, 10010);
    CHECK(!RlFecReportTake(10999, &r));
    CHECK(RlFecReportTake(11000, &r));
    CHECK(r.seq == 0 && r.dataShards == 20 && r.parityShards == 0 && r.missingShards == 0 &&
          r.unrecoveredBlocks == 0 && r.intervalMs == 1000);

    // A second without video still reports, with zero shards
    CHECK(RlFecReportTake(12000, &r));
    CHECK(r.seq == 1 && r.dataShards == 0 && r.intervalMs == 1000);

    // An unrecovered block is reported after a quarter second
    RL_FEC_BLOCK lost = block(3, 10, 2, 5, 0, true);
    RlFecReportNoteBlock(&seq, &lost, 12100);
    CHECK(!RlFecReportTake(12249, &r));
    CHECK(RlFecReportTake(12250, &r));
    CHECK(r.seq == 2 && r.unrecoveredBlocks == 1 && r.missingShards == 7 && r.intervalMs == 250);

    // A stall past five seconds starts afresh without a report
    CHECK(!RlFecReportTake(17251, &r));
    CHECK(RlFecReportTake(18251, &r));
    CHECK(r.seq == 3 && r.intervalMs == 1000);
}

static void runtimeSendsNothingWhileOffAndStartsAtZero(void) {
    RL_FEC_REPORT r;
    memset(&seq, 0, sizeof(seq));
    RlFecReportReset();
    CHECK(!RlFecReportEnabled());

    noteClean(1, 1000);
    CHECK(!RlFecReportTake(2000, &r)); // due but off: counts dropped, no sequence number used
    RlFecReportSetEnabled(true);
    noteClean(2, 2500);
    CHECK(RlFecReportTake(3000, &r));
    CHECK(r.seq == 0 && r.dataShards == 10);

    RlFecReportReset();
    CHECK(!RlFecReportEnabled());
    CHECK(!RlFecReportTake(10000, &r));
}

int main(void) {
    countsWhatItCouldSeeAndBlocksThatNeverCame();
    encodesTheWireForm();
    dueOnceASecondOrEarlyAfterLoss();
    runtimeReportsOnceASecondFromTheFirstBlock();
    runtimeSendsNothingWhileOffAndStartsAtZero();
    printf("clue_fec_report_tests: %s (%d failures)\n", failures ? "FAILED" : "ok", failures);
    return failures ? 1 : 0;
}
