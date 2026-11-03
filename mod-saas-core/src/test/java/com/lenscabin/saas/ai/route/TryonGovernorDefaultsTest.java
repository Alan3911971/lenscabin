package com.lenscabin.saas.ai.route;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 · TryonGovernorDefaults 默认值与安全解析单测（纯 JUnit5，无 Spring / 无 DB）。
 */
class TryonGovernorDefaultsTest {

    @Test
    void defaults_matchD17InitialValues() {
        TryonGovernorDefaults.Values d = TryonGovernorDefaults.Values.defaults();
        assertEquals(2, d.faildownThreshold());
        assertEquals(180L, d.minStandbySeconds());
        assertFalse(d.authFailDegrade());
        assertFalse(d.autoFailbackEnabled());
        assertEquals(3, d.probeSuccessStreak());
    }

    @Test
    void parse_nullAndEmpty_returnDefaults() {
        assertEquals(TryonGovernorDefaults.Values.defaults(), TryonGovernorDefaults.parse(null));
        assertEquals(TryonGovernorDefaults.Values.defaults(), TryonGovernorDefaults.parse(new HashMap<>()));
    }

    @Test
    void parse_legalValues_overrideDefaults() {
        Map<String, String> props = new HashMap<>();
        props.put(TryonGovernorDefaults.KEY_FAILDOWN_THRESHOLD, "3");
        props.put(TryonGovernorDefaults.KEY_MIN_STANDBY_SECONDS, "60");
        props.put(TryonGovernorDefaults.KEY_AUTH_FAIL_DEGRADE, "true");
        props.put(TryonGovernorDefaults.KEY_AUTO_FAILBACK_ENABLED, "on");
        props.put(TryonGovernorDefaults.KEY_PROBE_SUCCESS_STREAK, "5");

        TryonGovernorDefaults.Values v = TryonGovernorDefaults.parse(props);
        assertEquals(3, v.faildownThreshold());
        assertEquals(60L, v.minStandbySeconds());
        assertTrue(v.authFailDegrade());
        assertTrue(v.autoFailbackEnabled());
        assertEquals(5, v.probeSuccessStreak());
    }

    @Test
    void parse_blankOrNonNumeric_fallBackToDefaults() {
        Map<String, String> props = new HashMap<>();
        props.put(TryonGovernorDefaults.KEY_FAILDOWN_THRESHOLD, "abc");
        props.put(TryonGovernorDefaults.KEY_MIN_STANDBY_SECONDS, "");
        props.put(TryonGovernorDefaults.KEY_AUTH_FAIL_DEGRADE, "maybe");
        props.put(TryonGovernorDefaults.KEY_PROBE_SUCCESS_STREAK, "NaN");

        TryonGovernorDefaults.Values v = TryonGovernorDefaults.parse(props);
        assertEquals(2, v.faildownThreshold());
        assertEquals(180L, v.minStandbySeconds());
        assertFalse(v.authFailDegrade());
        assertEquals(3, v.probeSuccessStreak());
    }

    @Test
    void parse_outOfRange_fallBackToDefaults() {
        Map<String, String> props = new HashMap<>();
        props.put(TryonGovernorDefaults.KEY_FAILDOWN_THRESHOLD, "0");      // 低于下限
        props.put(TryonGovernorDefaults.KEY_MIN_STANDBY_SECONDS, "-5");    // 低于下限
        props.put(TryonGovernorDefaults.KEY_PROBE_SUCCESS_STREAK, "99999"); // 高于上限

        TryonGovernorDefaults.Values v = TryonGovernorDefaults.parse(props);
        assertEquals(2, v.faildownThreshold());
        assertEquals(180L, v.minStandbySeconds());
        assertEquals(3, v.probeSuccessStreak());
    }

    @Test
    void parse_booleanFalseVariants_accepted() {
        Map<String, String> props = new HashMap<>();
        props.put(TryonGovernorDefaults.KEY_AUTO_FAILBACK_ENABLED, "0");
        TryonGovernorDefaults.Values v = TryonGovernorDefaults.parse(props);
        assertFalse(v.autoFailbackEnabled());
    }
}
