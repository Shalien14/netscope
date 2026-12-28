package com.netscope.discovery;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;

final class NumericAddressParser {

    private NumericAddressParser() {}

    static InetAddress parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String address = value.strip();
        if (isIpv4Literal(address)) {
            String[] octets = address.split("\\.");
            byte[] bytes = new byte[4];
            for (int i = 0; i < octets.length; i++) {
                bytes[i] = (byte) Integer.parseInt(octets[i]);
            }
            try {
                return InetAddress.getByAddress(bytes);
            } catch (IOException impossible) {
                return null;
            }
        }
        if (address.indexOf(':') < 0 || !address.matches("[0-9a-fA-F:.%A-Za-z_-]+")) {
            return null;
        }
        try {
            InetAddress parsed = InetAddress.getByName(address);
            return parsed instanceof Inet6Address || address.indexOf(':') >= 0
                    ? parsed : null;
        } catch (IOException | SecurityException exception) {
            return null;
        }
    }

    private static boolean isIpv4Literal(String address) {
        String[] octets = address.split("\\.", -1);
        if (octets.length != 4) {
            return false;
        }
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3
                    || !octet.chars().allMatch(Character::isDigit)) {
                return false;
            }
            try {
                if (Integer.parseInt(octet) > 255) {
                    return false;
                }
            } catch (NumberFormatException exception) {
                return false;
            }
        }
        return true;
    }
}
