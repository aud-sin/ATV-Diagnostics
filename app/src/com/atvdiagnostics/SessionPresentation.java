package com.atvdiagnostics;

import java.io.File;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.Date;
import java.util.Locale;

/** Presentation only; session timestamps and sizes on disk remain untouched. */
final class SessionPresentation {
    static String date(File file, Locale locale) {
        long timestamp;
        try { timestamp = Long.parseLong(file.getName().split("-", 2)[0]); }
        catch (NumberFormatException e) { timestamp = file.lastModified(); }
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
            .format(new Date(timestamp));
    }

    static String date(long timestamp, Locale locale, String unknown) {
        if (timestamp < 0) return unknown;
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
            .format(new Date(timestamp));
    }

    static String size(long bytes, Locale locale) {
        String[] units = {"B", "KiB", "MiB", "GiB", "TiB", "PiB", "EiB"};
        double value = bytes;
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        NumberFormat format = NumberFormat.getNumberInstance(locale);
        format.setMaximumFractionDigits(unit == 0 ? 0 : 1);
        return format.format(value) + " " + units[unit];
    }

    static String duration(long millis) {
        long seconds = millis / 1000;
        return String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }
}
