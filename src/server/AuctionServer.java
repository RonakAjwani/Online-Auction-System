package server;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/**
 * Main entry point for the Auction Server.
 *
 * Starts four components:
 * 1. StreamServer for live socket-based broadcasts (port 5000)
 * 2. AuctionServiceImpl -- RMI service with authentication and persistence
 * 3. RMI Registry binding (port 1099)
 * 4. AuctionTimer -- background thread for auto-closing expired items
 *
 * Also registers a JVM shutdown hook to persist auction state on Ctrl+C.
 */
public class AuctionServer {

    private static final int RMI_PORT = 1099;
    private static final int STREAM_PORT = 5000;

    public static void main(String[] args) {
        try {
            System.out.println();
            System.out.println("  +----------------------------------------------+");
            System.out.println("  |       ONLINE AUCTION SYSTEM SERVER           |");
            System.out.println("  |       Distributed Computing Project          |");
            System.out.println("  +----------------------------------------------+");
            System.out.println();

            // -- Step 1: Start the Stream Server --
            System.out.println("  [1/5] Starting Stream Server...");
            StreamServer streamServer = new StreamServer(STREAM_PORT);
            streamServer.start();

            // -- Step 2: Create the RMI service implementation --
            System.out.println("  [2/5] Initializing Auction Service...");
            AuctionServiceImpl auctionService = new AuctionServiceImpl(streamServer);

            // -- Step 3: Load saved state or seed fresh items --
            System.out.println("  [3/5] Loading auction state...");
            auctionService.initialize();

            // -- Step 4: Create RMI registry and bind the service --
            System.out.println("  [4/5] Starting RMI Registry...");
            Registry registry = LocateRegistry.createRegistry(RMI_PORT);
            registry.rebind("AuctionService", auctionService);

            // -- Step 5: Start the auction timer --
            System.out.println("  [5/5] Starting Auction Timer...");
            AuctionTimer timer = new AuctionTimer(auctionService.getItemsMap(), streamServer);
            timer.start();

            // -- Register shutdown hook for persistence --
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("\n  Server shutting down...");
                timer.stop();
                auctionService.saveState();
                System.out.println("  [OK] Shutdown complete. State saved.\n");
            }));

            System.out.println();
            System.out.println("  +----------------------------------------------+");
            System.out.println("  |  [OK] SERVER IS RUNNING                      |");
            System.out.println("  |  RMI Registry  : localhost:" + RMI_PORT + "              |");
            System.out.println("  |  Stream Server : localhost:" + STREAM_PORT + "              |");
            System.out.println("  |  Service Name  : AuctionService              |");
            System.out.println("  +----------------------------------------------+");
            System.out.println("  |  Auction Timer : Active (every 5s)           |");
            System.out.println("  |  Persistence   : Saves on shutdown           |");
            System.out.println("  |  Authentication: Register/Login              |");
            System.out.println("  |  Admin Account : admin / admin123            |");
            System.out.println("  +----------------------------------------------+");
            System.out.println("  |  Press Ctrl+C to shut down (state saved)     |");
            System.out.println("  +----------------------------------------------+");
            System.out.println();

            // Keep the main thread alive
            Thread.currentThread().join();

        } catch (Exception e) {
            System.err.println("  [ERROR] Server failed to start: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
