package com.netscope.collector;

import com.netscope.traffic.TrafficSourceScope;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrafficCollectorAdapterTest {
    private static final Instant AT = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void parsesLinuxProcInterfaceCountersAndSkipsLoopbackByDefault() {
        String proc = "Inter-| Receive | Transmit\n"
                + " face |bytes packets errs drop fifo frame compressed multicast|bytes packets errs drop fifo colls carrier compressed\n"
                + "  lo: 10 1 0 0 0 0 0 0 20 1 0 0 0 0 0 0\n"
                + " en0: 100 2 0 0 0 0 0 0 200 3 0 0 0 0 0 0\n";
        var snapshots = LinuxProcInterfaceCounterSource.parse(
                proc, TrafficSourceScope.HOST_TRAFFIC, Set.of(), AT);
        assertEquals(1, snapshots.size());
        assertEquals("en0", snapshots.getFirst().entityId());
        assertEquals(100L, snapshots.getFirst().rxBytes());
        assertEquals(200L, snapshots.getFirst().txBytes());
    }

    @Test
    void parsesMacNetstatFixtureAndUsesConfiguredInterfaceFilter() {
        String output = "Name Mtu Network Address Ipkts Ierrs Ibytes Opkts Oerrs Obytes Coll\n"
                + "en0 1500 <Link#6> aa:bb 10 0 1000 20 0 2000 0\n"
                + "en0 1500 192.168.1/24 192.168.1.2 1 0 30 2 0 40 0\n"
                + "lo0 16384 <Link#1> 00 1 0 50 1 0 60 0\n";
        var snapshots = MacOsNetstatInterfaceCounterSource.parse(
                output, TrafficSourceScope.HOST_TRAFFIC, Set.of("en0"), AT);
        assertEquals(1, snapshots.size());
        assertEquals(1000L, snapshots.getFirst().rxBytes());
        assertEquals(2000L, snapshots.getFirst().txBytes());
    }

    @Test
    void nftablesReadsOnlyConfiguredCountersAndReportsMissingOnes() {
        CollectorConfiguration configuration = new CollectorConfiguration(
                true, Duration.ofSeconds(10), Duration.ofDays(7), Duration.ofSeconds(30),
                TrafficSourceScope.HOST_TRAFFIC, Set.of(),
                List.of(new NftablesCounterBinding("client_upload",
                        com.netscope.traffic.TrafficCounterDirection.UPLOAD,
                        "192.168.1.10", null, null)),
                "nft", Duration.ofSeconds(5));
        CommandExecutor executor = (command, timeout) -> new CommandResult(0,
                "{\"nftables\":[{\"counter\":{\"family\":\"inet\",\"table\":\"filter\","
                        + "\"name\":\"client_upload\",\"bytes\":1234,\"packets\":4}},"
                        + "{\"counter\":{\"name\":\"unconfigured\",\"bytes\":999}}]}",
                "");
        var adapter = new LinuxNftablesCounterSource(configuration.nftablesBindings(), configuration.nftCommand(), configuration.commandTimeout(), executor, true);
        var batch = adapter.collect(AT);
        assertEquals(1, batch.snapshots().size());
        assertEquals(1234L, batch.snapshots().getFirst().txBytes());
        assertTrue(batch.health().detail() == null || batch.health().detail().contains("missing"));
    }

    @Test
    void nftablesNeverRunsOnUnsupportedPlatform() {
        CommandExecutor executor = (command, timeout) -> {
            throw new AssertionError("command must not run");
        };
        var adapter = new LinuxNftablesCounterSource(List.of(
                new NftablesCounterBinding("c",
                        com.netscope.traffic.TrafficCounterDirection.DOWNLOAD,
                        "192.168.1.10", null, null)),
                "nft", Duration.ofSeconds(5), executor, false);
        var batch = adapter.collect(AT);
        assertEquals("UNSUPPORTED", batch.health().status().name());
    }

    @Test
    void macRuntimeAdapterRemainsHostScopedEvenWhenGenericInterfaceScopeIsNetworkTotal() {
        var configuration = new CollectorConfiguration(true, Duration.ofSeconds(10), Duration.ofDays(7),
                Duration.ofSeconds(30), TrafficSourceScope.NETWORK_TOTAL, Set.of(), List.of(), "nft", Duration.ofSeconds(5));
        var adapters = TrafficCollectorRuntime.platformAdapters(configuration,
                (command, timeout) -> new CommandResult(0, "", ""), "Mac OS X");
        assertEquals(TrafficSourceScope.HOST_TRAFFIC, adapters.getFirst().source().scope());
        assertTrue(!adapters.getFirst().source().capabilities().perDevice());
    }

    @Test
    void nftablesDoesNotClaimPerDeviceCapabilityWithoutExplicitBindings() {
        var adapter = new LinuxNftablesCounterSource(List.of(), "nft", Duration.ofSeconds(5),
                (command, timeout) -> new CommandResult(0, "{\"nftables\":[]}", ""), true);
        assertTrue(!adapter.source().capabilities().perDevice());
    }
}
