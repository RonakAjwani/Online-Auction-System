package client;

import common.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;
import java.util.Scanner;

/**
 * Interactive CLI client for the Online Auction System.
 *
 * This client demonstrates two distributed communication patterns:
 *   1. RMI (request-response): Calling remote methods like placeBid(), getAuctionItems()
 *   2. Socket Stream (push-based): Background thread receives live notifications
 *
 * Supports registration with password and login for returning users.
 * Admin users get additional menu options (Add Item).
 *
 * Multiple instances of this client can run simultaneously to simulate
 * concurrent bidders in the auction.
 */
public class AuctionClient {

    private static final String SERVER_HOST = "localhost";
    private static final int RMI_PORT = 1099;

    private static AuctionService auctionService;
    private static String bidderId;
    private static String bidderName;
    private static boolean isAdmin = false;

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);

        try {
            System.out.println();
            System.out.println("  +----------------------------------------------+");
            System.out.println("  |       ONLINE AUCTION SYSTEM CLIENT           |");
            System.out.println("  |       Distributed Computing Project          |");
            System.out.println("  +----------------------------------------------+");
            System.out.println();

            // -- Step 1: Connect to RMI Registry --
            System.out.println("  Connecting to auction server at " + SERVER_HOST + ":" + RMI_PORT + "...");
            Registry registry = LocateRegistry.getRegistry(SERVER_HOST, RMI_PORT);
            auctionService = (AuctionService) registry.lookup("AuctionService");
            System.out.println("  [OK] Connected to Auction Service via RMI!");

            // -- Step 2: Register or Login --
            System.out.println();
            boolean authenticated = false;
            while (!authenticated) {
                System.out.println("  +----------------------------------------------+");
                System.out.println("  |            AUTHENTICATION                    |");
                System.out.println("  +----------------------------------------------+");
                System.out.println("  |  1. Register (new user)                      |");
                System.out.println("  |  2. Login (returning user)                   |");
                System.out.println("  +----------------------------------------------+");
                System.out.print("  > Choose: ");
                String authChoice = scanner.nextLine().trim();

                if (authChoice.equals("1")) {
                    authenticated = handleRegister(scanner);
                } else if (authChoice.equals("2")) {
                    authenticated = handleLogin(scanner);
                } else {
                    System.out.println("  [ERROR] Invalid choice. Enter 1 or 2.\n");
                }
            }

            // Check admin status
            isAdmin = auctionService.isAdmin(bidderId);
            if (isAdmin) {
                System.out.println("  [OK] Admin privileges active.\n");
            }

            // Check for won auctions (winner notification on login)
            java.util.List<AuctionItem> wonItems = auctionService.getWonAuctions(bidderId);
            if (!wonItems.isEmpty()) {
                System.out.println("  +----------------------------------------------+");
                System.out.println("  |  CONGRATULATIONS! You have won:              |");
                System.out.println("  +----------------------------------------------+");
                for (AuctionItem item : wonItems) {
                    System.out.printf("  |  - %-35s  |%n",
                        item.getName() + " (Rs." + String.format("%.2f", item.getCurrentHighestBid()) + ")");
                }
                System.out.println("  +----------------------------------------------+\n");
            }

            // -- Step 3: Connect to the Stream Server --
            int streamPort = auctionService.getStreamPort();
            startStreamListener(SERVER_HOST, streamPort);
            System.out.println("  [OK] Connected to Live Stream on port " + streamPort);
            System.out.println();

            // -- Step 4: Interactive menu loop --
            boolean running = true;
            while (running) {
                printMenu();
                System.out.print("  > Choose an option: ");
                String input = scanner.nextLine().trim();

                switch (input) {
                    case "1":
                        viewAuctionItems();
                        break;
                    case "2":
                        placeBid(scanner);
                        break;
                    case "3":
                        viewHighestBid(scanner);
                        break;
                    case "4":
                        viewBidHistory(scanner);
                        break;
                    case "5":
                        if (isAdmin) {
                            addNewItem(scanner);
                        } else {
                            System.out.println("  [ERROR] Only admin can add items.\n");
                        }
                        break;
                    case "6":
                        if (isAdmin) {
                            endAuctionEarly(scanner);
                        } else {
                            System.out.println("  [ERROR] Only admin can end auctions early.\n");
                        }
                        break;
                    case "7":
                        if (isAdmin) {
                            deleteItem(scanner);
                        } else {
                            System.out.println("  [ERROR] Only admin can delete items.\n");
                        }
                        break;
                    case "8":
                        running = false;
                        System.out.println("\n  Goodbye, " + bidderName + "! Thanks for bidding.\n");
                        break;
                    default:
                        System.out.println("  [ERROR] Invalid option. Please choose 1-8.\n");
                }
            }

        } catch (Exception e) {
            System.err.println("\n  [ERROR] " + e.getMessage());
            System.err.println("  Make sure the server is running first!\n");
            e.printStackTrace();
        } finally {
            scanner.close();
        }
    }

    // ================================================================
    //  Authentication Handlers
    // ================================================================

    /**
     * Handles new user registration with name + password.
     */
    private static boolean handleRegister(Scanner scanner) {
        try {
            System.out.print("\n  Enter your name: ");
            String name = scanner.nextLine().trim();

            System.out.print("  Enter a password: ");
            String password = scanner.nextLine().trim();

            if (name.isEmpty() || password.isEmpty()) {
                System.out.println("  [ERROR] Name and password cannot be empty.\n");
                return false;
            }

            String result = auctionService.registerBidder(name, password);

            if (result.startsWith("ERROR:")) {
                System.out.println("  [ERROR] " + result.substring(6) + "\n");
                return false;
            }

            bidderId = result;
            bidderName = name;
            System.out.println("  [OK] Registered as: " + bidderName + " (ID: " + bidderId + ")\n");
            return true;

        } catch (Exception e) {
            System.err.println("  [ERROR] Registration failed: " + e.getMessage() + "\n");
            return false;
        }
    }

    /**
     * Handles existing user login with name + password.
     */
    private static boolean handleLogin(Scanner scanner) {
        try {
            System.out.print("\n  Enter your name: ");
            String name = scanner.nextLine().trim();

            System.out.print("  Enter your password: ");
            String password = scanner.nextLine().trim();

            if (name.isEmpty() || password.isEmpty()) {
                System.out.println("  [ERROR] Name and password cannot be empty.\n");
                return false;
            }

            String result = auctionService.loginBidder(name, password);

            if (result.startsWith("ERROR:")) {
                System.out.println("  [ERROR] " + result.substring(6) + "\n");
                return false;
            }

            bidderId = result;
            bidderName = name;
            System.out.println("  [OK] Welcome back, " + bidderName + "! (ID: " + bidderId + ")\n");
            return true;

        } catch (Exception e) {
            System.err.println("  [ERROR] Login failed: " + e.getMessage() + "\n");
            return false;
        }
    }

    // ================================================================
    //  Menu & Actions
    // ================================================================

    /**
     * Prints the interactive menu.
     */
    private static void printMenu() {
        System.out.println("  +----------------------------------------------+");
        System.out.println("  |              AUCTION MENU                    |");
        System.out.println("  +----------------------------------------------+");
        System.out.println("  |  1. View All Auction Items                   |");
        System.out.println("  |  2. Place a Bid                              |");
        System.out.println("  |  3. View Highest Bid for an Item             |");
        System.out.println("  |  4. View Bid History for an Item             |");
        if (isAdmin) {
            System.out.println("  |  5. Add New Auction Item [ADMIN]             |");
            System.out.println("  |  6. End Auction Early [ADMIN]                |");
            System.out.println("  |  7. Delete Auction Item [ADMIN]              |");
        } else {
            System.out.println("  |  5. Add New Auction Item [ADMIN ONLY]        |");
            System.out.println("  |  6. End Auction Early [ADMIN ONLY]           |");
            System.out.println("  |  7. Delete Auction Item [ADMIN ONLY]         |");
        }
        System.out.println("  |  8. Exit                                     |");
        System.out.println("  +----------------------------------------------+");
    }

    /**
     * Fetches and displays all auction items via RMI.
     */
    private static void viewAuctionItems() {
        try {
            List<AuctionItem> items = auctionService.getAuctionItems();
            System.out.println("\n  ============= AUCTION ITEMS =============\n");
            if (items.isEmpty()) {
                System.out.println("  No items available.\n");
            } else {
                for (AuctionItem item : items) {
                    System.out.println(item);
                    System.out.println();
                }
            }
        } catch (Exception e) {
            System.err.println("  [ERROR] Failed to fetch items: " + e.getMessage());
        }
    }

    /**
     * Prompts for item ID and amount, then calls placeBid() via RMI.
     */
    private static void placeBid(Scanner scanner) {
        try {
            System.out.print("\n  Enter Item ID: ");
            int itemId = Integer.parseInt(scanner.nextLine().trim());

            System.out.print("  Enter Bid Amount (Rs.): ");
            double amount = Double.parseDouble(scanner.nextLine().trim());

            String result = auctionService.placeBid(itemId, bidderId, amount);
            System.out.println("\n  " + result + "\n");

        } catch (NumberFormatException e) {
            System.out.println("  [ERROR] Invalid input. Please enter valid numbers.\n");
        } catch (Exception e) {
            System.err.println("  [ERROR] Failed to place bid: " + e.getMessage());
        }
    }

    /**
     * Prompts for item ID and displays the highest bid via RMI.
     */
    private static void viewHighestBid(Scanner scanner) {
        try {
            System.out.print("\n  Enter Item ID: ");
            int itemId = Integer.parseInt(scanner.nextLine().trim());

            Bid highestBid = auctionService.getHighestBid(itemId);
            if (highestBid == null) {
                System.out.println("  No bids yet for Item #" + itemId + "\n");
            } else {
                System.out.println("\n  ======= HIGHEST BID FOR ITEM #" + itemId + " =======\n");
                System.out.println(highestBid);
                System.out.println();
            }

        } catch (NumberFormatException e) {
            System.out.println("  [ERROR] Invalid input. Please enter a valid item ID.\n");
        } catch (Exception e) {
            System.err.println("  [ERROR] Failed to fetch bid: " + e.getMessage());
        }
    }

    /**
     * Prompts for item details and calls addAuctionItem() via RMI.
     * Only accessible to admin users.
     */
    private static void addNewItem(Scanner scanner) {
        try {
            System.out.print("\n  Item Name: ");
            String name = scanner.nextLine().trim();

            System.out.print("  Description: ");
            String description = scanner.nextLine().trim();

            System.out.print("  Starting Price (Rs.): ");
            double price = Double.parseDouble(scanner.nextLine().trim());

            System.out.print("  Duration (minutes): ");
            int duration = Integer.parseInt(scanner.nextLine().trim());

            String result = auctionService.addAuctionItem(name, description, price, duration, bidderId);

            if (result.startsWith("ERROR:")) {
                System.out.println("\n  [ERROR] " + result.substring(6) + "\n");
            } else {
                System.out.println("\n  " + result + "\n");
            }

        } catch (NumberFormatException e) {
            System.out.println("  [ERROR] Invalid input. Please enter valid numbers.\n");
        } catch (Exception e) {
            System.err.println("  [ERROR] Failed to add item: " + e.getMessage());
        }
    }

    /**
     * Starts a background daemon thread that connects to the Stream Server
     * and prints live notifications as they arrive.
     *
     * This is the push-based, event-driven part of the system.
     * The client does NOT poll -- the server pushes updates via the socket.
     */
    /**
     * Prompts for item ID and displays the complete bid history via RMI.
     */
    private static void viewBidHistory(Scanner scanner) {
        try {
            System.out.print("\n  Enter Item ID: ");
            int itemId = Integer.parseInt(scanner.nextLine().trim());

            java.util.List<Bid> history = auctionService.getBidHistory(itemId);
            if (history.isEmpty()) {
                System.out.println("  No bids yet for Item #" + itemId + "\n");
            } else {
                System.out.println("\n  ======= BID HISTORY FOR ITEM #" + itemId + " =======");
                System.out.printf("  %-4s %-15s %-15s %s%n", "#", "Bidder", "Amount", "Time");
                System.out.println("  " + "-".repeat(55));
                int count = 1;
                for (Bid bid : history) {
                    System.out.printf("  %-4d %-15s Rs.%-12.2f %s%n",
                        count++,
                        bid.getBidderName(),
                        bid.getAmount(),
                        bid.getTimestamp().format(
                            java.time.format.DateTimeFormatter.ofPattern("dd-MMM HH:mm:ss")));
                }
                System.out.println();
            }

        } catch (NumberFormatException e) {
            System.out.println("  [ERROR] Invalid input. Please enter a valid item ID.\n");
        } catch (Exception e) {
            System.err.println("  [ERROR] Failed to fetch bid history: " + e.getMessage());
        }
    }

    /**
     * Admin-only: end an auction immediately and announce the winner.
     */
    private static void endAuctionEarly(Scanner scanner) {
        try {
            System.out.print("\n  Enter Item ID to end early: ");
            int itemId = Integer.parseInt(scanner.nextLine().trim());

            String result = auctionService.endAuctionEarly(itemId, bidderId);
            if (result.startsWith("ERROR:")) {
                System.out.println("  [ERROR] " + result.substring(6) + "\n");
            } else {
                System.out.println("  " + result + "\n");
            }
        } catch (NumberFormatException e) {
            System.out.println("  [ERROR] Invalid input. Please enter a valid item ID.\n");
        } catch (Exception e) {
            System.err.println("  [ERROR] Failed to end auction: " + e.getMessage());
        }
    }

    /**
     * Admin-only: delete an auction item permanently.
     */
    private static void deleteItem(Scanner scanner) {
        try {
            System.out.print("\n  Enter Item ID to delete: ");
            int itemId = Integer.parseInt(scanner.nextLine().trim());

            String result = auctionService.deleteAuctionItem(itemId, bidderId);
            if (result.startsWith("ERROR:")) {
                System.out.println("  [ERROR] " + result.substring(6) + "\n");
            } else {
                System.out.println("  " + result + "\n");
            }
        } catch (NumberFormatException e) {
            System.out.println("  [ERROR] Invalid input. Please enter a valid item ID.\n");
        } catch (Exception e) {
            System.err.println("  [ERROR] Failed to delete item: " + e.getMessage());
        }
    }

    /**
     * Starts a background daemon thread that connects to the Stream Server
     * and prints live notifications as they arrive.
     *
     * Implements fault-tolerant reconnection with exponential backoff:
     * if the TCP stream drops, the client retries at 2s, 4s, 8s, 16s
     * intervals (capped at 30s) until the server is back.
     */
    private static void startStreamListener(String host, int port) {
        Thread streamThread = new Thread(() -> {
            long backoff = 2000;           // Start at 2 seconds
            final long MAX_BACKOFF = 30000; // Cap at 30 seconds

            while (true) {
                try (Socket socket = new Socket(host, port);
                     BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {

                    // Reset backoff on successful connection
                    backoff = 2000;

                    String line;
                    while ((line = reader.readLine()) != null) {
                        System.out.println("\n  [NOTIFICATION] " + line);
                        System.out.print("  > Choose an option: ");
                    }
                    // Server closed connection gracefully
                    System.err.println("\n  [STREAM] Server closed connection.");

                } catch (Exception e) {
                    System.err.println("\n  [STREAM] Connection lost. Reconnecting in " + (backoff / 1000) + "s...");
                }

                // Wait before retrying
                try {
                    Thread.sleep(backoff);
                    backoff = Math.min(backoff * 2, MAX_BACKOFF); // Exponential backoff
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
        streamThread.setDaemon(true);  // Dies when main thread exits
        streamThread.start();
    }
}
