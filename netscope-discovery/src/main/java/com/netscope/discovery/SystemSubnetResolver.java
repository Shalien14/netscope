
package com.netscope.discovery;

import com.netscope.core.discovery.SubnetResolver;
import com.netscope.core.model.LocalSubnet;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.Optional;

public class SystemSubnetResolver implements SubnetResolver {

    @Override
    public Optional<LocalSubnet> resolveSubnet(
            String interfaceName
    ) throws IOException {

        NetworkInterface networkInterface =
                NetworkInterface.getByName(interfaceName);

        if (networkInterface == null) {
            throw new IOException(
                    "Interface not found: " + interfaceName
            );
        }

        if (!networkInterface.isUp()
                || networkInterface.isLoopback()) {
            throw new IOException(
                    "Interface is not usable: " + interfaceName
            );
        }

        for (InterfaceAddress interfaceAddress
                : networkInterface.getInterfaceAddresses()) {

            InetAddress address = interfaceAddress.getAddress();

            if (!(address instanceof Inet4Address)) {
                continue;
            }

            int prefixLength =
                    interfaceAddress.getNetworkPrefixLength();

            if (prefixLength < 1 || prefixLength > 30) {
                continue;
            }

            long ip = toUnsignedInt(address.getAddress());

            long mask = (0xFFFFFFFFL << (32 - prefixLength))
                    & 0xFFFFFFFFL;

            long network = ip & mask;
            long broadcast = network | (~mask & 0xFFFFFFFFL);

            return Optional.of(new LocalSubnet(
                    interfaceName,
                    address.getHostAddress(),
                    prefixLength,
                    toIpv4(network),
                    toIpv4(broadcast)
            ));
        }

        return Optional.empty();
    }

    private long toUnsignedInt(byte[] bytes) {

        return ((long) (bytes[0] & 0xFF) << 24)
                | ((long) (bytes[1] & 0xFF) << 16)
                | ((long) (bytes[2] & 0xFF) << 8)
                | (long) (bytes[3] & 0xFF);
    }

    private String toIpv4(long value) {

        return ((value >> 24) & 0xFF) + "."
                + ((value >> 16) & 0xFF) + "."
                + ((value >> 8) & 0xFF) + "."
                + (value & 0xFF);
    }
}
