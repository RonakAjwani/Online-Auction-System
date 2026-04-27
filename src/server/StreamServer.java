package server;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Socket-based Stream Server for real-time broadcast notifications.
 *
 * This runs alongside the RMI server and continuously pushes live updates
 * to ALL connected clients using TCP socket streaming -- no polling required.
 *
 * Also runs a heartbeat daemon that sends [PING] every 3 seconds,
 * allowing clients to detect dead connections quickly.
 *
 * Demonstrates: Event-driven communication and Heartbeating in distributed systems.
 */
public class StreamServer {

    private final int port;
    private ServerSocket serverSocket;

    private static final long HEARTBEAT_INTERVAL_MS = 3000; // 3 seconds

    // Thread-safe list of output streams -- one per connected client
    private final CopyOnWriteArrayList<PrintWriter> clientWriters = new CopyOnWriteArrayList<>();

    public StreamServer(int port) {
        this.port = port;
    }

    /**
     * Starts the stream server in a background daemon thread.
     * Continuously accepts new client connections and registers them.
     * Also starts the heartbeat daemon.
     */
    public void start() {
        // Accept loop
        Thread acceptThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(port);
                System.out.println("  * Stream Server listening on port " + port);

                while (true) {
                    Socket clientSocket = serverSocket.accept();
                    PrintWriter writer = new PrintWriter(clientSocket.getOutputStream(), true);
                    clientWriters.add(writer);

                    // Send a welcome message to the newly connected client
                    writer.println("[STREAM] Connected to live auction stream. You will receive real-time updates.");

                    System.out.println("  * Stream client connected: " + clientSocket.getInetAddress()
                        + " (total: " + clientWriters.size() + ")");
                }
            } catch (IOException e) {
                System.err.println("  [ERROR] Stream Server error: " + e.getMessage());
            }
        });
        acceptThread.setDaemon(true);
        acceptThread.start();

        // Heartbeat daemon
        Thread heartbeatThread = new Thread(() -> {
            System.out.println("  * Heartbeat daemon started (every " + (HEARTBEAT_INTERVAL_MS / 1000) + "s)");
            while (true) {
                try {
                    Thread.sleep(HEARTBEAT_INTERVAL_MS);
                    ping();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
        heartbeatThread.setDaemon(true);
        heartbeatThread.setName("HeartbeatDaemon");
        heartbeatThread.start();
    }

    /**
     * Sends a silent [PING] to all clients.
     * Clients use this to detect whether the server is still alive.
     */
    private void ping() {
        List<PrintWriter> deadWriters = new ArrayList<>();
        for (PrintWriter writer : clientWriters) {
            writer.println("[PING]");
            if (writer.checkError()) {
                deadWriters.add(writer);
            }
        }
        if (!deadWriters.isEmpty()) {
            clientWriters.removeAll(deadWriters);
        }
    }

    /**
     * Broadcast a message to ALL connected stream clients.
     * Automatically removes disconnected/broken clients.
     *
     * @param message the notification text to push
     */
    public void broadcast(String message) {
        List<PrintWriter> deadWriters = new ArrayList<>();

        for (PrintWriter writer : clientWriters) {
            try {
                writer.println("[STREAM] " + message);
                if (writer.checkError()) {
                    deadWriters.add(writer);
                }
            } catch (Exception e) {
                deadWriters.add(writer);
            }
        }

        // Clean up disconnected clients
        if (!deadWriters.isEmpty()) {
            clientWriters.removeAll(deadWriters);
            System.out.println("  * Removed " + deadWriters.size() + " disconnected stream client(s).");
        }
    }

    /**
     * Returns the number of currently connected stream clients.
     */
    public int getConnectedCount() {
        return clientWriters.size();
    }

    public int getPort() {
        return port;
    }
}
