package com.netscope.api;

import com.netscope.api.dto.ApiErrorResponse;
import com.netscope.api.dto.TrafficDeviceUsageDetailResponse;
import com.netscope.api.dto.TrafficCoverageResponse;
import com.netscope.api.dto.TrafficDeviceUsageListResponse;
import com.netscope.api.dto.TrafficHistoryResponse;
import com.netscope.api.dto.TrafficRatesResponse;
import com.netscope.api.dto.TrafficSourcesResponse;
import com.netscope.api.dto.TrafficUnattributedResponse;
import com.netscope.api.dto.TrafficUsageSummaryResponse;
import com.netscope.api.dto.TrafficAttributionDecisionResponse;
import com.netscope.api.dto.TrafficSourceSelectionDecisionResponse;
import com.netscope.api.dto.TrafficReconciliationResponse;
import com.netscope.api.dto.TrafficPeriodComparisonResponse;
import com.netscope.api.dto.TrafficConfidenceDistributionResponse;
import com.netscope.api.dto.TrafficAuditPageResponse;
import com.netscope.discovery.NetScopeRuntime;
import com.netscope.traffic.DeviceUsageSort;
import com.netscope.traffic.TrafficHistoryResolution;
import com.netscope.traffic.TrafficPeriod;
import com.netscope.traffic.TrafficQueryService;
import com.netscope.traffic.TrafficAuditPage;
import com.netscope.traffic.TrafficAttributionDecision;
import com.netscope.traffic.TrafficSourceSelectionDecision;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * Read-only traffic accounting endpoints. There is no ingestion endpoint: measurements are
 * produced only by the embedded local collector or trusted in-process accounting.
 */
@RestController
@RequestMapping("/api/v1/traffic")
public class TrafficController {
    private static final int MAX_DEVICE_LIMIT = TrafficQueryService.MAX_DEVICE_LIMIT;
    private static final int DEFAULT_DEVICE_LIMIT = 10;

    private final NetScopeRuntime runtime;

    public TrafficController(NetScopeRuntime runtime) {
        this.runtime = runtime;
    }

    @GetMapping("/summary")
    @Operation(summary = "Get traffic totals for the host, network total, per-device, and unattributed scopes")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Traffic summary"),
            @ApiResponse(responseCode = "400", description = "The requested period is invalid",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public TrafficUsageSummaryResponse summary(
            @Parameter(description = "Period: day, week, month, or total")
            @RequestParam(name = "period", defaultValue = "day") String period) {
        return TrafficResponseMapper.summary(service().summary(TrafficPeriod.parse(period)));
    }

    @GetMapping("/comparison")
    @Operation(summary = "Compare an elapsed day, week, or month with the preceding equivalent period")
    public TrafficPeriodComparisonResponse comparison(
            @RequestParam(name = "period", defaultValue = "day") String period) {
        return TrafficResponseMapper.comparison(service().comparison(TrafficPeriod.parse(period)));
    }

    @GetMapping("/confidence-distribution")
    @Operation(summary = "Get traffic distribution by persisted attribution confidence")
    public TrafficConfidenceDistributionResponse confidenceDistribution(
            @RequestParam(name = "period", defaultValue = "day") String period) {
        return TrafficResponseMapper.confidenceDistribution(
                service().confidenceDistribution(TrafficPeriod.parse(period)));
    }

    @GetMapping("/rates")
    @Operation(summary = "Get current measured traffic rates per scope and entity")
    public TrafficRatesResponse rates() {
        return TrafficResponseMapper.rates(service().rates());
    }

    @GetMapping("/devices")
    @Operation(summary = "Get measured per-device usage ranking; devices without measurements are omitted")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Per-device usage ranking"),
            @ApiResponse(responseCode = "400", description = "Invalid period, limit, or sort",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public TrafficDeviceUsageListResponse devices(
            @RequestParam(name = "period", defaultValue = "day") String period,
            @RequestParam(name = "limit", defaultValue = "10") String limit,
            @RequestParam(name = "sort", defaultValue = "total") String sort) {
        TrafficPeriod parsedPeriod = TrafficPeriod.parse(period);
        int parsedLimit = parseLimit(limit);
        DeviceUsageSort parsedSort = DeviceUsageSort.parse(sort);
        Instant now = Instant.now();
        var usage = service().deviceUsage(parsedPeriod, parsedLimit, parsedSort);
        return TrafficResponseMapper.deviceUsageList(parsedPeriod, now, parsedSort, parsedLimit, usage);
    }

    @GetMapping("/devices/{deviceId}/usage")
    @Operation(summary = "Get measured traffic usage for one known device")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Device usage or explicit unsupported state"),
            @ApiResponse(responseCode = "400", description = "Invalid device id or period",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "The device is not registered",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public TrafficDeviceUsageDetailResponse deviceUsage(
            @PathVariable("deviceId") String deviceId,
            @RequestParam(name = "period", defaultValue = "day") String period) {
        UUID parsedDeviceId = parseUuid(deviceId, "deviceId");
        TrafficPeriod parsedPeriod = TrafficPeriod.parse(period);
        requireKnownDevice(parsedDeviceId);
        return TrafficResponseMapper.deviceUsageDetail(service().deviceUsage(parsedDeviceId, parsedPeriod));
    }

    @GetMapping("/history")
    @Operation(summary = "Get hourly or daily traffic history from durable UTC hourly rollups")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Traffic history"),
            @ApiResponse(responseCode = "400", description = "Invalid time range, resolution, or device id",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "The requested device is not registered",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public TrafficHistoryResponse history(
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "resolution", defaultValue = "hour") String resolution,
            @RequestParam(name = "deviceId", required = false) String deviceId) {
        TrafficHistoryResolution parsedResolution = TrafficHistoryResolution.parse(resolution);
        Instant parsedTo = to == null || to.isBlank() ? Instant.now() : parseInstant(to, "to");
        Instant parsedFrom = from == null || from.isBlank()
                ? parsedTo.minus(parsedResolution == TrafficHistoryResolution.HOUR
                ? Duration.ofHours(24) : Duration.ofDays(30))
                : parseInstant(from, "from");
        UUID parsedDeviceId = deviceId == null || deviceId.isBlank()
                ? null : parseUuid(deviceId, "deviceId");
        if (parsedDeviceId != null) {
            requireKnownDevice(parsedDeviceId);
        }
        return TrafficResponseMapper.history(
                service().history(parsedFrom, parsedTo, parsedResolution, parsedDeviceId));
    }

    @GetMapping("/unattributed")
    @Operation(summary = "Get measured bytes that could not be attributed to devices, with breakdowns")
    public TrafficUnattributedResponse unattributed(
            @RequestParam(name = "period", defaultValue = "day") String period) {
        return TrafficResponseMapper.unattributed(service().unattributed(TrafficPeriod.parse(period)));
    }

    @GetMapping("/sources")
    @Operation(summary = "List known traffic sources with capabilities and latest health")
    public TrafficSourcesResponse sources() {
        return TrafficResponseMapper.sources(Instant.now(), service().sources());
    }

    @GetMapping("/coverage")
    @Operation(summary = "Assess per-device measurement capability and configured network coverage")
    public TrafficCoverageResponse coverage() {
        return TrafficResponseMapper.coverage(runtime.trafficCoverageAssessment());
    }

    @GetMapping("/attribution/decisions")
    @Operation(summary = "List persisted attribution decisions; page/pageSize provide stable snapshot pagination")
    public Object attributionDecisions(
            @RequestParam(name = "limit", required = false) String limit,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "pageSize", required = false) String pageSize,
            @RequestParam(name = "snapshotAt", required = false) String snapshotAt) {
        if (page == null && pageSize == null && snapshotAt == null) {
            return runtime.trafficAuditService().attributionDecisions(parseAuditLimit(limit == null ? "100" : limit)).stream()
                    .map(TrafficResponseMapper::attribution).toList();
        }
        int parsedPage = parsePage(page);
        int parsedPageSize = parsePageSize(pageSize);
        Instant snapshot = parseSnapshot(snapshotAt);
        TrafficAuditPage<TrafficAttributionDecision> result = runtime.trafficAuditService()
                .attributionPage(parsedPage, parsedPageSize, snapshot);
        return new TrafficAuditPageResponse<>(result.items().stream().map(TrafficResponseMapper::attribution).toList(),
                result.page(), result.pageSize(), result.hasMore(), result.snapshotAt());
    }

    @GetMapping("/attribution/decisions/{measurementKey}")
    @Operation(summary = "Get one persisted attribution decision")
    public TrafficAttributionDecisionResponse attributionDecision(@PathVariable String measurementKey) {
        return runtime.trafficAuditService().attributionDecision(measurementKey)
                .map(TrafficResponseMapper::attribution)
                .orElseThrow(() -> new ApiResourceNotFoundException("Attribution decision"));
    }

    @GetMapping("/source-selection/decisions")
    @Operation(summary = "List persisted source-selection decisions; page/pageSize provide stable snapshot pagination")
    public Object sourceSelectionDecisions(
            @RequestParam String domainId, @RequestParam(name = "limit", required = false) String limit,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "pageSize", required = false) String pageSize,
            @RequestParam(name = "snapshotAt", required = false) String snapshotAt) {
        if (page == null && pageSize == null && snapshotAt == null) {
            return runtime.trafficAuditService().sourceSelectionDecisions(domainId, parseAuditLimit(limit == null ? "100" : limit)).stream()
                    .map(TrafficResponseMapper::selection).toList();
        }
        int parsedPage = parsePage(page);
        int parsedPageSize = parsePageSize(pageSize);
        Instant snapshot = parseSnapshot(snapshotAt);
        TrafficAuditPage<TrafficSourceSelectionDecision> result = runtime.trafficAuditService()
                .sourceSelectionPage(domainId, parsedPage, parsedPageSize, snapshot);
        return new TrafficAuditPageResponse<>(result.items().stream().map(TrafficResponseMapper::selection).toList(),
                result.page(), result.pageSize(), result.hasMore(), result.snapshotAt());
    }

    @GetMapping("/source-selection/decisions/{decisionId}")
    @Operation(summary = "Get one persisted source-selection decision")
    public TrafficSourceSelectionDecisionResponse sourceSelectionDecision(@PathVariable String decisionId) {
        long id = parseDecisionId(decisionId);
        return runtime.trafficAuditService().sourceSelectionDecision(id)
                .map(value -> TrafficResponseMapper.selection(value, id))
                .orElseThrow(() -> new ApiResourceNotFoundException("Source-selection decision"));
    }

    @GetMapping("/reconciliation")
    @Operation(summary = "Reconcile compatible aggregate, attributed, and unattributed traffic")
    public TrafficReconciliationResponse reconciliation(
            @RequestParam(required = false) String domainId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        Instant parsedTo = to == null || to.isBlank() ? Instant.now() : parseInstant(to, "to");
        Instant parsedFrom = from == null || from.isBlank() ? parsedTo.minus(Duration.ofDays(1)) : parseInstant(from, "from");
        return TrafficResponseMapper.reconciliation(runtime.trafficReconciliationService()
                .reconcile(domainId, parsedFrom, parsedTo, Instant.now()));
    }

    private TrafficQueryService service() {
        return runtime.trafficQueryService();
    }

    private void requireKnownDevice(UUID deviceId) {
        boolean known = runtime.devices().stream().anyMatch(device -> device.id().equals(deviceId));
        if (!known) {
            throw new ApiResourceNotFoundException("Device");
        }
    }

    private static int parseLimit(String raw) {
        int value;
        try {
            value = Integer.parseInt(raw == null ? "" : raw.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("limit must be an integer");
        }
        if (value < 1 || value > MAX_DEVICE_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_DEVICE_LIMIT);
        }
        return value;
    }

    private static int parseAuditLimit(String raw) {
        int value;
        try { value = Integer.parseInt(raw == null ? "" : raw.trim()); }
        catch (NumberFormatException exception) { throw new IllegalArgumentException("limit must be an integer"); }
        if (value < 1 || value > 1000) throw new IllegalArgumentException("limit must be between 1 and 1000");
        return value;
    }

    private static int parsePage(String raw) {
        if (raw == null || raw.isBlank()) return 1;
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < 1) throw new IllegalArgumentException("page must be at least 1");
            return value;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("page must be an integer");
        }
    }

    private static int parsePageSize(String raw) {
        if (raw == null || raw.isBlank()) return com.netscope.traffic.TrafficAuditService.MAX_PAGE_SIZE;
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < 1 || value > com.netscope.traffic.TrafficAuditService.MAX_PAGE_SIZE) {
                throw new IllegalArgumentException("pageSize must be between 1 and " + com.netscope.traffic.TrafficAuditService.MAX_PAGE_SIZE);
            }
            return value;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("pageSize must be an integer");
        }
    }

    private static Instant parseSnapshot(String raw) {
        if (raw == null || raw.isBlank()) return Instant.now();
        return parseInstant(raw, "snapshotAt");
    }

    private static long parseDecisionId(String raw) {
        try {
            long value = Long.parseLong(raw == null ? "" : raw.trim());
            if (value < 1) throw new IllegalArgumentException("decisionId must be positive");
            return value;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("decisionId must be a positive integer");
        }
    }

    private static UUID parseUuid(String raw, String name) {
        try {
            return UUID.fromString(raw == null ? "" : raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(name + " must be a UUID");
        }
    }

    private static Instant parseInstant(String raw, String name) {
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(name + " must be an ISO-8601 instant");
        }
    }
}
