package com.queueless.network.discovery;

import java.util.List;
import java.util.Optional;

/**
 * Standalone demonstration program for {@link DiscoveryClient}.
 * <p>
 * Demonstrates zero-configuration local server discovery, timeout handling,
 * multi-server detection, and endpoint hand-off to {@code CustomerClient} and {@code StaffClient}.
 * </p>
 * <p>
 * Usage:
 * <pre>
 *   java com.queueless.network.discovery.DiscoveryClientDemo [--discovery-port &lt;port&gt;] [--broadcast-ip &lt;ip&gt;] [--timeout &lt;ms&gt;] [--all]
 * </pre>
 * </p>
 */
public class DiscoveryClientDemo {

    public static void main(String[] args) {
        int discoveryPort = DiscoveryConfig.DEFAULT_DISCOVERY_PORT;
        String broadcastAddress = DiscoveryConfig.DEFAULT_BROADCAST_ADDRESS;
        int timeoutMs = DiscoveryConfig.DEFAULT_TOTAL_TIMEOUT_MS;
        String fallbackHost = "127.0.0.1";
        int fallbackPort = 9090;
        boolean discoverAll = false;

        for (int i = 0; i < args.length; i++) {
            if ("--discovery-port".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                discoveryPort = Integer.parseInt(args[++i]);
            } else if ("--broadcast-ip".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                broadcastAddress = args[++i];
            } else if ("--timeout".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                timeoutMs = Integer.parseInt(args[++i]);
            } else if ("--fallback-host".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                fallbackHost = args[++i];
            } else if ("--fallback-port".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                fallbackPort = Integer.parseInt(args[++i]);
            } else if ("--all".equalsIgnoreCase(args[i])) {
                discoverAll = true;
            } else if ("--help".equalsIgnoreCase(args[i]) || "-h".equalsIgnoreCase(args[i])) {
                printHelp();
                return;
            }
        }

        System.out.println("==================================================================");
        System.out.println("        QueueLess – UDP Broadcast Discovery Client Demo           ");
        System.out.println("==================================================================");
        System.out.println("Target UDP Discovery Port: " + discoveryPort);
        System.out.println("Broadcast IP Address     : " + broadcastAddress);
        System.out.println("Total Timeout Deadline   : " + timeoutMs + " ms");
        System.out.println("Configured Fallback      : " + fallbackHost + ":" + fallbackPort);
        System.out.println("------------------------------------------------------------------");

        DiscoveryClient client = new DiscoveryClient(discoveryPort, broadcastAddress, timeoutMs, DiscoveryConfig.DEFAULT_MAX_ATTEMPTS);

        if (discoverAll) {
            System.out.println("[SCAN] Scanning local subnet for ALL active QueueLess servers...");
            List<DiscoveryResult> results = client.discoverAllServers(timeoutMs);

            if (results.isEmpty()) {
                System.out.println("[TIMEOUT] No QueueLess servers detected on the local network within " + timeoutMs + " ms.");
            } else {
                System.out.println("[FOUND] Detected " + results.size() + " active server(s):");
                for (int i = 0; i < results.size(); i++) {
                    DiscoveryResult r = results.get(i);
                    System.out.println("  " + (i + 1) + ". " + r.getServerName() +
                            " at " + r.toEndpointString() +
                            " (Latency: " + r.getResponseTimeMs() + " ms)");
                }
            }
        } else {
            System.out.println("[PROBE] Broadcasting discovery probe across network interfaces...");
            long start = System.currentTimeMillis();
            Optional<DiscoveryResult> resultOpt = client.discoverServer();
            long elapsed = System.currentTimeMillis() - start;

            if (resultOpt.isPresent()) {
                DiscoveryResult result = resultOpt.get();
                System.out.println();
                System.out.println("==================== [DISCOVERY SUCCESS] =========================");
                System.out.println("Server Instance Name : " + result.getServerName());
                System.out.println("Discovered Server IP : " + result.getHost());
                System.out.println("Actual TCP Port      : " + result.getTcpPort());
                System.out.println("Round-Trip Latency   : " + result.getResponseTimeMs() + " ms (Total elapsed: " + elapsed + " ms)");
                System.out.println("Full Endpoint String : " + result.toEndpointString());
                System.out.println("Fallback Flag        : " + result.isFallback());
                System.out.println("==================================================================");
                System.out.println();
                System.out.println("[INTEGRATION HAND-OFF CODE]");
                System.out.println("  CustomerClient customer = new CustomerClient(\"" + result.getHost() + "\", " + result.getTcpPort() + ");");
                System.out.println("  customer.connect();");
                System.out.println("  // or:");
                System.out.println("  StaffClient staff = new StaffClient(\"" + result.getHost() + "\", " + result.getTcpPort() + ");");
                System.out.println("  staff.connect();");
            } else {
                System.out.println();
                System.out.println("[TIMEOUT] Discovery probe timed out after " + elapsed + " ms.");
                System.out.println("[POLICY] Automatic connection to localhost is disabled per protocol safety rules.");
                System.out.println("[OPTIONAL FALLBACK] If caller chooses to use fallback:");
                DiscoveryResult fallback = DiscoveryResult.createFallback(fallbackHost, fallbackPort);
                System.out.println("  Using fallback endpoint: " + fallback.toEndpointString() + " (isFallback=" + fallback.isFallback() + ")");
                System.out.println("  CustomerClient customer = new CustomerClient(\"" + fallback.getHost() + "\", " + fallback.getTcpPort() + ");");
            }
        }
        System.out.println();
    }

    private static void printHelp() {
        System.out.println("QueueLess DiscoveryClientDemo options:");
        System.out.println("  --discovery-port <port>   UDP discovery port (default: 8888)");
        System.out.println("  --broadcast-ip <ip>       Broadcast IP address (default: 255.255.255.255)");
        System.out.println("  --timeout <ms>            Total discovery deadline in ms (default: 3000)");
        System.out.println("  --fallback-host <host>    Optional fallback host (default: 127.0.0.1)");
        System.out.println("  --fallback-port <port>    Optional fallback port (default: 9090)");
        System.out.println("  --all                     Collect all servers on subnet rather than first");
        System.out.println("  --help, -h                Show this help message");
    }
}
