package com.huseyin.taskhub.ciprobe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Throwaway: proves the CI gate turns red on a failing test (#29). Never merge. */
class CiRedProbeTest {

    @Test
    void failsOnPurpose() {
        assertThat(1 + 1).isEqualTo(3);
    }
}
