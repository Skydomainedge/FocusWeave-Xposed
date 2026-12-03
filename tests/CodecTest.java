package io.github.skydomainedge.focusweave.policy;

import java.util.Random;

/** Android-derived org.json test jar, not android.jar stubs. Does not claim Android runtime validation. */
public final class CodecTest {
    static int assertions;
    static final String PREFIX = "{\"schema\":1,\"revision\":1,\"enabled\":true,\"rules\":";
    static final String RULE = "{\"packageName\":\"com.example.player\",\"uid\":10101,\"enabled\":true,\"ignoreGain\":true,\"ignoreTransient\":true,\"duck\":\"IGNORE\",\"polite\":true,\"sources\":[\"com.example.source\"]}";
    static final String GOOD = PREFIX + "[" + RULE + "]}";
    static void check(boolean ok, String name) {
        assertions++; if (!ok) throw new AssertionError(name);
    }
    static void bad(String input) {
        check(ConfigCodec.decode(input) == PolicySnapshot.DISABLED, "must fully disable: " + input);
    }
    public static void main(String[] args) {
        PolicySnapshot p = ConfigCodec.decode(GOOD);
        check(p.enabled && p.revision == 1 && !p.experimental37 && p.rules.size() == 1, "valid wire root");
        PolicySnapshot.Rule r = p.rules.get(0);
        check(r.uid == 10101 && r.packageName.equals("com.example.player") && r.enabled && r.ignoreGain
                && r.ignoreTransient && r.polite && r.duck == PolicySnapshot.Duck.IGNORE
                && r.sources.get(0).equals("com.example.source"), "all wire fields");
        p = ConfigCodec.decode("{\"schema\":1,\"revision\":9223372036854775807,\"rules\":[{\"packageName\":\"com.example.player\",\"uid\":10101}]}");
        check(p != PolicySnapshot.DISABLED && !p.enabled && !p.experimental37 && p.revision == Long.MAX_VALUE, "exact long and defaults");
        r = p.rules.get(0);
        check(!r.enabled && !r.ignoreGain && !r.ignoreTransient && !r.polite && r.duck == PolicySnapshot.Duck.SYSTEM && r.sources.isEmpty(), "all rule defaults");
        check(ConfigCodec.decode(GOOD.replace("\"uid\":10101", "\"uid\":1010101")).rules.get(0).uid == 1010101, "multiuser encoded UID");
        check(ConfigCodec.decode(GOOD.replace("\"enabled\":true,\"rules\"", "\"enabled\":true,\"experimental37\":true,\"rules\"")).experimental37, "explicit 37");
        bad(null); bad(""); bad(" "); bad("{}"); bad("[]"); bad("null"); bad("\"root\"");
        bad(GOOD + "junk"); bad(GOOD + "{}"); bad(GOOD.replace("\"schema\":1", "\"schema\":2"));
        bad(GOOD.replace("\"schema\":1", "\"schema\":1.0"));
        bad(GOOD.replace("\"revision\":1", "\"revision\":-1"));
        bad(GOOD.replace("\"revision\":1", "\"revision\":9223372036854775808"));
        bad(GOOD.replace("\"revision\":1", "\"revision\":\"1\""));
        bad(GOOD.replace("\"enabled\":true", "\"enabled\":\"true\""));
        bad(GOOD.replace("\"enabled\":true", "\"enabled\":null"));
        bad(GOOD.replace("\"uid\":10101", "\"uid\":10101.5"));
        bad(GOOD.replace("\"uid\":10101", "\"uid\":-1"));
        bad(GOOD.replace("\"uid\":10101", "\"uid\":1000"));
        bad(GOOD.replace("\"uid\":10101", "\"uid\":2147483648"));
        bad(GOOD.replace("\"uid\":10101", "\"uid\":\"10101\""));
        bad(GOOD.replace("\"duck\":\"IGNORE\"", "\"duck\":\"ignore\""));
        bad(GOOD.replace("\"duck\":\"IGNORE\"", "\"duck\":false"));
        bad(GOOD.replace("\"sources\":[\"com.example.source\"]", "\"sources\":null"));
        bad(GOOD.replace("com.example.source", "bad..name"));
        bad(GOOD.replace("\"com.example.source\"", "false"));
        bad(GOOD.replace("com.example.player", "x"));
        bad(GOOD.replace("com.example.player", "a".repeat(256) + ".b"));
        bad(GOOD.replace("\"revision\":1", "\"revision\":1,\"unknown\":false"));
        bad(GOOD.replace("\"uid\":10101", "\"uid\":10101,\"unknown\":false"));
        bad(GOOD.replace("\"revision\":1", "\"revision\":1,\"revision\":2"));
        bad(GOOD.replace("\"revision\":1", "\"revision\":1,\"\\u0072evision\":2"));
        bad(GOOD.replace("\"schema\"", "schema")); bad("/*comment*/" + GOOD);
        bad(PREFIX + "[" + RULE + ",false]}");
        bad(PREFIX + "[" + RULE + "," + RULE + "]}");
        bad(PREFIX + "[" + (RULE + ",").repeat(128) + RULE + "]}");
        bad(GOOD.replace("\"sources\":[\"com.example.source\"]", "\"sources\":[" + "\"com.example.source\",".repeat(32) + "\"com.example.last\"]"));
        bad(GOOD.replace("\"com.example.source\"", "\"com.example.source\",\"com.example.source\""));
        bad(" ".repeat(PolicySnapshot.MAX_JSON_CHARS + 1));
        bad("[".repeat(1000) + "0" + "]".repeat(1000));
        // Bounded malformed-input fuzzing: decode must not throw, recurse unboundedly, or enable policies.
        Random random = new Random(665407);
        for (int i = 0; i < 2000; i++) {
            StringBuilder malformed = new StringBuilder("!");
            for (int j = 0, n = random.nextInt(200); j < n; j++) malformed.append((char) random.nextInt(128));
            bad(malformed.toString());
        }
        System.out.println("PASS CodecTest: " + assertions + " assertions; strict whole-snapshot fallback");
    }
}
