/*
 *
 * APRSWelcomeCenter
 * Copyright (c) 2026 John Rokicki KC1VMZ
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public
 * License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see
 * https://www.gnu.org/licenses/.
 *
 * http://www.kc1vmz.com
 */
package com.kc1vmz.aprswc.communication;

import java.util.Locale;
import java.util.regex.Pattern;

public final class AprsCallsign {
    private static final Pattern TEXT = Pattern.compile("[A-Z0-9]{3,9}(?:-[A-Z0-9]{1,2})?", Pattern.CASE_INSENSITIVE);
    private static final Pattern AX25 =
            Pattern.compile("[A-Z0-9]{1,6}(?:-(?:[0-9]|1[0-5]))?", Pattern.CASE_INSENSITIVE);

    private AprsCallsign() {}

    public static boolean isTextAddress(String callsign) {
        return callsign != null
                && callsign.length() <= 9
                && TEXT.matcher(callsign).matches();
    }

    public static String normalize(String callsign) {
        String upper = callsign.toUpperCase(Locale.ROOT);
        return upper.endsWith("-0") ? upper.substring(0, upper.length() - 2) : upper;
    }

    public static boolean supportsSource(String type, String callsign) {
        return switch (type) {
            case "KISS_TCP", "KISS_SERIAL", "KENWOOD_SERIAL" -> callsign != null
                    && AX25.matcher(callsign).matches();
            default -> true;
        };
    }
}
