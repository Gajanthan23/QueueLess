package com.queueless.network.discovery;

import java.util.Scanner;

/**
 * Standalone demonstration program for {@link DiscoveryServer}.
 * <p>
 * Allows evaluators and developers to run the UDP discovery responder independently
 * from the command line, customize the advertised TCP port, and observe live discovery requests.
 * </p>
 * <p>
 * Usage:
 * <pre>
 *   java com.queueless.network.discovery.DiscoveryServerDemo [--discovery-port &lt;port&gt;] [--tcp-port &lt;port&gt;] [--name &lt;name&gt;] [--advertised-ip &lt;ip&gt;]
 * </pre>
 * </p>
 */
public class DiscoveryServerDemo {

    public static void main(String[] args) {
        int discoveryPort = DiscoveryConfig.DEFAULT_DISCOVERY_PORT;
        int tcpPort = 9090;
        String serverName = DiscoveryConfig.DEFAULT_SERVER_NAME;
        String advertisedIp = null;

        for (int i = 0; i < args.length; i++) {
            if ("--discovery-port".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                discoveryPort = Integer.parseInt(args[++i]);
            } else if ("--tcp-port".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                tcpPort = Integer.parseInt(args[++i]);
            } else if ("--name".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                serverName = args[++i];
            } else if ("--advertised-ip".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                advertisedIp = args[++i];
            } else if ("--help".equalsIgnoreCase(args[i]) || "-h".equalsIgnoreCase(args[i])) {
                printHelp();
                return;
            }
        }

        System.out.println("==================================================================");
        System.out.println("        QueueLess – UDP Broadcast Discovery Server Demo           ");
        System.out.println("==================================================================");
        System.out.println("Discovery UDP Port : " + discoveryPort);
        System.out.println("Advertised TCP Port: " + tcpPort);
        System.out.println("Server Identifier  : " + serverName);
        System.out.println("Advertised Address : " + (advertisedIp != null ? advertisedIp : "[Auto-detected packet source IP]"));
        System.out.println("------------------------------------------------------------------");

        DiscoveryServer server = new DiscoveryServer(discoveryPort, tcpPort, serverName, advertisedIp);

        try {
            server.start();
            System.out.println("[READY] Discovery server is actively listening on UDP port " + server.getBoundPort() + ".");
            System.out.println("[READY] When clients send broadcast queries, this server will respond with TCP port " + tcpPort + ".");
            System.out.println();
            System.out.println("Press [ENTER] to stop the discovery server...");

            // Add JVM shutdown hook for graceful termination on Ctrl+C
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (server.isRunning()) {
                    System.out.println("\n[STOPPING] Shutting down DiscoveryServer...");
                    server.stop();
                    System.out.println("[STOPPED] DiscoveryServer terminated cleanly.");
                }
            }));

            // Wait for user input to exit
            try (Scanner scanner = new Scanner(System.in)) {
                if (scanner.hasNextLine()) {
                    scanner.nextLine();
                }
            }

            System.out.println("[STOPPING] Stopping discovery server...");
            server.stop();
            System.out.println("[SUCCESS] Server stopped cleanly. Exiting demo.");

        } catch (Exception e) {
            System.err.println("[ERROR] Failed to run DiscoveryServer: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void printHelp() {
        System.out.println("QueueLess DiscoveryServerDemo options:");
        System.out.println("  --discovery-port <port>   UDP discovery port (default: 8888)");
        System.out.println("  --tcp-port <port>         Actual TCP port to advertise (default: 9090)");
        System.out.println("  --name <name>             Server name (default: QueueLessCentralServer)");
        System.out.println("  --advertised-ip <ip>      Optional IP to advertise (default: auto packet IP)");
        System.out.println("  --help, -h                Show this help message");
    }
}
