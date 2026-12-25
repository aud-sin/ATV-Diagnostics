package com.atvdiagnostics;

import java.io.File;
import java.util.Locale;
import java.util.TimeZone;

/** Verify R09's display formatting without changing the durable session schema. */
public final class SessionPresentationTest {
    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }

    public static void main(String[] args) {
        equal("0 B", SessionPresentation.size(0, Locale.US));
        equal("1,023 B", SessionPresentation.size(1023, Locale.US));
        equal("1 KiB", SessionPresentation.size(1024, Locale.US));
        equal("50.6 KiB", SessionPresentation.size(51814, Locale.US));
        equal("1.5 MiB", SessionPresentation.size(1572864, Locale.SIMPLIFIED_CHINESE));
        equal("2 GiB", SessionPresentation.size(2147483648L, Locale.US));
        equal("01:00:23", SessionPresentation.duration(3623000));
        equal("120:00:00", SessionPresentation.duration(432000000));

        TimeZone original = TimeZone.getDefault();
        try {
            File file = new File("0-test.interrupted.jsonl");
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            String english = SessionPresentation.date(file, Locale.US);
            if (!english.contains("Dec") || !english.contains("1969") || !english.contains("4:00"))
                throw new AssertionError("Expected local date, got " + english);
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            String chinese = SessionPresentation.date(file, Locale.SIMPLIFIED_CHINESE);
            if (!chinese.contains("1970") || !chinese.contains("8:00"))
                throw new AssertionError("Expected localized date, got " + chinese);
        } finally {
            TimeZone.setDefault(original);
        }
        System.out.println("R09 local date/time, duration and binary file-size checks passed");
    }
}
