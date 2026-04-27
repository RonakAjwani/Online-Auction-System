package server;

import common.*;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
// java.time.format.DateTimeFormatter removed (unused)
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implementation of the AuctionService RMI interface.
 *
 * This is where all the auction logic lives:
 * - Item management (seeded on startup or restored from persistence)
 * - Bidder registration with password authentication
 * - Admin role (only admin can add auction items)
 * - Bid processing with synchronized per-item locking
 * - Integration with StreamServer for real-time notifications
 * - Persistence support (save/load state to disk)
 *
 * Demonstrates: Remote invocation + concurrency control + authentication + persistence.
 */
public class AuctionServiceImpl extends UnicastRemoteObject implements AuctionService {
    private static final long serialVersionUID = 1L;

    // Admin credentials (pre-seeded)
    private static final String ADMIN_NAME = "admin";
    private static final String ADMIN_PASSWORD = "admin123";

    // Thread-safe storage for auction items (id -> item)
    private final ConcurrentHashMap<Integer, AuctionItem> items = new ConcurrentHashMap<>();

    // Thread-safe storage for registered bidders (id -> name)
    private final ConcurrentHashMap<String, String> bidders = new ConcurrentHashMap<>();

    // Bidder credentials (name lowercase -> password hash)
    private final ConcurrentHashMap<String, String> credentials = new ConcurrentHashMap<>();

    // Reverse lookup: name lowercase -> bidder ID
    private final ConcurrentHashMap<String, String> nameToId = new ConcurrentHashMap<>();

    // Bid history per item (id -> list of bids)
    private final ConcurrentHashMap<Integer, List<Bid>> bidHistory = new ConcurrentHashMap<>();

    // Reference to the stream server for broadcasting
    private final StreamServer streamServer;

    // Item ID counter
    private int nextItemId = 1;

    public AuctionServiceImpl(StreamServer streamServer) throws RemoteException {
        super();
        this.streamServer = streamServer;
    }

    /**
     * Initializes the service -- either loads saved state or seeds fresh items.
     * Always ensures the admin account exists.
     * Called by AuctionServer after construction.
     */
    public void initialize() {
        PersistenceManager.AuctionState saved = PersistenceManager.load();

        if (saved != null) {
            // Restore from saved state
            items.putAll(saved.items);
            bidders.putAll(saved.bidders);
            credentials.putAll(saved.credentials);
            nextItemId = saved.nextItemId;

            for (Map.Entry<Integer, List<Bid>> entry : saved.bidHistory.entrySet()) {
                bidHistory.put(entry.getKey(), Collections.synchronizedList(new ArrayList<>(entry.getValue())));
            }

            // Rebuild reverse lookup
            for (Map.Entry<String, String> entry : bidders.entrySet()) {
                nameToId.put(entry.getValue().toLowerCase(), entry.getKey());
            }

            System.out.println("  * Restored " + items.size() + " items, " + bidders.size() + " bidders.");
        } else {
            seedAuctionItems();
        }

        // Always ensure admin account exists
        ensureAdminAccount();
    }

    /**
     * Creates the admin account if it doesn't already exist.
     */
    private void ensureAdminAccount() {
        String key = ADMIN_NAME.toLowerCase();
        if (!credentials.containsKey(key)) {
            String adminId = "BID-ADMIN-001";
            bidders.put(adminId, ADMIN_NAME);
            credentials.put(key, hashPassword(ADMIN_PASSWORD));
            nameToId.put(key, adminId);
            System.out.println("  * Admin account created (username: " + ADMIN_NAME + ", password: " + ADMIN_PASSWORD + ")");
        } else {
            System.out.println("  * Admin account loaded from saved state.");
        }
    }

    /**
     * Seeds the auction with initial items loaded from seed_items.conf.
     * Edit that file to add/remove/change pre-loaded items without recompiling.
     * Falls back to 2 built-in defaults if the file is missing.
     */
    private void seedAuctionItems() {
        LocalDateTime now = LocalDateTime.now();
        java.io.File configFile = new java.io.File("seed_items.conf");

        if (configFile.exists()) {
            try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(configFile))) {
                String name = null, description = "No description provided.";
                double price = 0;
                int duration = 60; // default 60 minutes
                int count = 0;

                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("#") || line.isEmpty()) {
                        // Blank line between items -- flush if we have a complete item
                        if (name != null && price > 0) {
                            addItem(name, description, price, now.plusMinutes(duration));
                            count++;
                        }
                        name = null; description = "No description provided."; price = 0; duration = 60;
                        continue;
                    }
                    String[] parts = line.split("=", 2);
                    if (parts.length < 2) continue;
                    String key = parts[0].trim().toLowerCase();
                    String val = parts[1].trim();
                    switch (key) {
                        case "name":        name = val; break;
                        case "description": description = val; break;
                        case "price":       try { price = Double.parseDouble(val); } catch (NumberFormatException e) {} break;
                        case "duration":    try { duration = Integer.parseInt(val); } catch (NumberFormatException e) {} break;
                    }
                }
                // Flush last item (no trailing blank line needed)
                if (name != null && price > 0) {
                    addItem(name, description, price, now.plusMinutes(duration));
                    count++;
                }
                System.out.println("  * Loaded " + count + " item(s) from seed_items.conf");
                return;
            } catch (java.io.IOException e) {
                System.err.println("  [WARN] Could not read seed_items.conf: " + e.getMessage() + " -- using defaults.");
            }
        } else {
            System.out.println("  [WARN] seed_items.conf not found -- using built-in defaults.");
        }

        // Built-in fallback defaults
        addItem("Sample Item A", "A sample auction item -- edit seed_items.conf to customize", 500.00, now.plusMinutes(30));
        addItem("Sample Item B", "Another sample item -- edit seed_items.conf to customize", 1000.00, now.plusMinutes(60));
        System.out.println("  * Seeded " + items.size() + " default auction items.");
    }

    /**
     * Helper to add an item to the auction.
     */
    private void addItem(String name, String description, double startingPrice, LocalDateTime endTime) {
        int id = nextItemId++;
        AuctionItem item = new AuctionItem(id, name, description, startingPrice, endTime);
        items.put(id, item);
        bidHistory.put(id, Collections.synchronizedList(new ArrayList<>()));
    }

    // ================================================================
    //  Authentication
    // ================================================================

    /**
     * Hash a password using SHA-256.
     */
    private String hashPassword(String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(password.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    @Override
    public String registerBidder(String name, String password) throws RemoteException {
        // Strict validation
        if (name == null || name.trim().isEmpty()) {
            return "ERROR:Name cannot be empty.";
        }
        if (password == null || password.trim().isEmpty()) {
            return "ERROR:Password cannot be empty.";
        }

        String cleanName = name.trim();
        String cleanPass = password.trim();

        if (cleanName.length() < 2) {
            return "ERROR:Name must be at least 2 characters.";
        }
        if (cleanPass.length() < 4) {
            return "ERROR:Password must be at least 4 characters.";
        }

        String key = cleanName.toLowerCase();

        // Check if name is already taken
        if (credentials.containsKey(key)) {
            return "ERROR:Name '" + cleanName + "' is already registered. Please login instead.";
        }

        // Prevent registering with reserved name "admin"
        if (key.equals("admin")) {
            return "ERROR:The name 'admin' is reserved. Please use the Login option for admin access.";
        }

        String bidderId = "BID-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        bidders.put(bidderId, cleanName);
        credentials.put(key, hashPassword(cleanPass));
        nameToId.put(key, bidderId);

        System.out.println("  * New bidder registered: " + cleanName + " (" + bidderId + ")");
        streamServer.broadcast(cleanName + " has joined the auction!");

        return bidderId;
    }

    @Override
    public String loginBidder(String name, String password) throws RemoteException {
        // Strict validation
        if (name == null || name.trim().isEmpty()) {
            return "ERROR:Name cannot be empty.";
        }
        if (password == null || password.trim().isEmpty()) {
            return "ERROR:Password cannot be empty.";
        }

        String key = name.trim().toLowerCase();

        if (!credentials.containsKey(key)) {
            return "ERROR:No account found for '" + name.trim() + "'. Please register first.";
        }

        String storedHash = credentials.get(key);
        if (!storedHash.equals(hashPassword(password.trim()))) {
            return "ERROR:Incorrect password for '" + name.trim() + "'.";
        }

        String bidderId = nameToId.get(key);
        String displayName = bidders.get(bidderId);

        System.out.println("  * Bidder logged in: " + displayName + " (" + bidderId + ")");
        streamServer.broadcast(displayName + " is back in the auction!");

        return bidderId;
    }

    @Override
    public boolean isAdmin(String bidderId) throws RemoteException {
        if (bidderId == null) return false;
        String name = bidders.get(bidderId);
        return name != null && name.toLowerCase().equals(ADMIN_NAME);
    }

    // ================================================================
    //  RMI Interface Implementation
    // ================================================================

    @Override
    public List<AuctionItem> getAuctionItems() throws RemoteException {
        // Return a snapshot list (not the internal map)
        return new ArrayList<>(items.values());
    }

    @Override
    public Bid getHighestBid(int itemId) throws RemoteException {
        AuctionItem item = items.get(itemId);
        if (item == null) {
            return null;
        }

        List<Bid> bids = bidHistory.get(itemId);
        if (bids == null || bids.isEmpty()) {
            return null;
        }

        // Return the last bid (which is the highest, since we only accept higher bids)
        return bids.get(bids.size() - 1);
    }

    @Override
    public List<Bid> getBidHistory(int itemId) throws RemoteException {
        List<Bid> bids = bidHistory.get(itemId);
        if (bids == null) {
            return new ArrayList<>();
        }
        // Return a snapshot copy (safe for RMI marshalling)
        synchronized (bids) {
            return new ArrayList<>(bids);
        }
    }

    /**
     * Place a bid on an auction item.
     *
     * CRITICAL: This method uses synchronized(item) for fine-grained locking.
     * Two clients bidding on DIFFERENT items can proceed in parallel,
     * but two clients bidding on the SAME item are serialized to prevent
     * race conditions (lost updates).
     */
    @Override
    public String placeBid(int itemId, String bidderId, double amount) throws RemoteException {
        // Validate bidder
        String bidderName = bidders.get(bidderId);
        if (bidderName == null) {
            return "[ERROR] You are not registered. Please register first.";
        }

        // Validate item
        AuctionItem item = items.get(itemId);
        if (item == null) {
            return "[ERROR] Item #" + itemId + " does not exist.";
        }

        // -- Synchronized block -- fine-grained lock on the item --
        synchronized (item) {
            // Check if auction is still active
            if (item.getStatus() == AuctionItem.Status.CLOSED) {
                return "[ERROR] Auction for '" + item.getName() + "' has ended.";
            }

            // Check if auction has expired
            if (LocalDateTime.now().isAfter(item.getEndTime())) {
                item.setStatus(AuctionItem.Status.CLOSED);
                streamServer.broadcast("AUCTION CLOSED for '" + item.getName() + "'! "
                    + (item.getHighestBidderName() != null
                        ? "Winner: " + item.getHighestBidderName() + " with Rs." + String.format("%.2f", item.getCurrentHighestBid())
                        : "No bids were placed."));
                return "[ERROR] Auction for '" + item.getName() + "' has just ended!";
            }

            // Check minimum bid (must beat starting price if no bids yet)
            double minimumBid = item.getCurrentHighestBid() > 0
                ? item.getCurrentHighestBid()
                : item.getStartingPrice();

            if (amount <= minimumBid) {
                return String.format("[ERROR] Bid too low! Current highest: Rs.%.2f. You must bid higher than Rs.%.2f.",
                    minimumBid, minimumBid);
            }

            // -- Accept the bid --
            String previousBidder = item.getHighestBidderName();

            item.setCurrentHighestBid(amount);
            item.setHighestBidderId(bidderId);
            item.setHighestBidderName(bidderName);

            Bid bid = new Bid(bidderId, bidderName, itemId, amount);
            bidHistory.get(itemId).add(bid);

            System.out.printf("  * Bid accepted: %s bid Rs.%.2f on '%s'%n", bidderName, amount, item.getName());

            // -- Broadcast to all stream clients --
            if (previousBidder != null) {
                streamServer.broadcast(String.format(
                    "%s just outbid %s with Rs.%.2f on '%s'!",
                    bidderName, previousBidder, amount, item.getName()
                ));
            } else {
                streamServer.broadcast(String.format(
                    "%s placed the first bid of Rs.%.2f on '%s'!",
                    bidderName, amount, item.getName()
                ));
            }

            // -- Trigger proxy bidding agents (if any were outbid) --
            resolveProxyBids(item, bidderId);

            return String.format("[OK] Bid accepted! You are now the highest bidder on '%s' with Rs.%.2f.",
                item.getName(), amount);

        } // end synchronized(item)
    }

    @Override
    public int getStreamPort() throws RemoteException {
        return streamServer.getPort();
    }

    @Override
    public long getServerTime() throws RemoteException {
        return System.currentTimeMillis();
    }

    // ================================================================
    //  Proxy (Automatic) Bidding
    // ================================================================

    @Override
    public String setProxyBid(int itemId, String bidderId, double maxAmount) throws RemoteException {
        String bidderName = bidders.get(bidderId);
        if (bidderName == null) {
            return "ERROR:You must be registered.";
        }

        AuctionItem item = items.get(itemId);
        if (item == null) {
            return "ERROR:Item #" + itemId + " does not exist.";
        }

        synchronized (item) {
            if (item.getStatus() == AuctionItem.Status.CLOSED) {
                return "ERROR:Auction for '" + item.getName() + "' has already ended.";
            }

            double minimumBid = item.getCurrentHighestBid() > 0
                ? item.getCurrentHighestBid()
                : item.getStartingPrice();

            if (maxAmount <= minimumBid) {
                return String.format("ERROR:Max bid must be higher than current price Rs.%.2f.", minimumBid);
            }

            // If the proxy bidder can already outbid the current leader, do it immediately
            if (!bidderId.equals(item.getHighestBidderId())) {
                double autoBid = minimumBid + Math.max(1.0, minimumBid * 0.02);
                if (autoBid <= maxAmount) {
                    item.ensureProxyMaps();
                    item.setProxyBid(bidderId, bidderName, maxAmount);

                    String prevBidder = item.getHighestBidderName();
                    item.setCurrentHighestBid(autoBid);
                    item.setHighestBidderId(bidderId);
                    item.setHighestBidderName(bidderName);

                    Bid bid = new Bid(bidderId, bidderName, itemId, autoBid);
                    bidHistory.get(itemId).add(bid);

                    String msg = prevBidder != null
                        ? String.format("[AUTO-BID] %s (proxy) outbid %s with Rs.%.2f on '%s'!",
                            bidderName, prevBidder, autoBid, item.getName())
                        : String.format("[AUTO-BID] %s (proxy) placed Rs.%.2f on '%s'!",
                            bidderName, autoBid, item.getName());

                    streamServer.broadcast(msg);
                    return String.format("[OK] Proxy bid set! Auto-bid of Rs.%.2f placed immediately. Will auto-bid up to Rs.%.2f.",
                        autoBid, maxAmount);
                }
            }

            // Just register the proxy limit for future outbids
            item.ensureProxyMaps();
            item.setProxyBid(bidderId, bidderName, maxAmount);
            return String.format("[OK] Proxy bid set! You will automatically bid up to Rs.%.2f on '%s'.",
                maxAmount, item.getName());
        }
    }

    /**
     * Resolves proxy bids after a new bid lands on an item.
     * Called from within synchronized(item) in placeBid().
     *
     * Finds the highest-limit proxy agent that was just outbid,
     * and fires a counter-bid on their behalf if they can still afford it.
     *
     * @param item        the item that just received a new bid
     * @param winnerIdNow the bidderId who just placed the new (triggering) bid
     */
    private void resolveProxyBids(AuctionItem item, String winnerIdNow) {
        item.ensureProxyMaps();
        java.util.Map<String, Double> proxyLimits = item.getProxyBidLimits();
        java.util.Map<String, String> proxyNames = item.getProxyBidderNames();

        if (proxyLimits.isEmpty()) return;

        // Find the best proxy agent who was outbid (not the current winner)
        String bestProxyId = null;
        double bestLimit = 0;
        for (java.util.Map.Entry<String, Double> entry : proxyLimits.entrySet()) {
            String pid = entry.getKey();
            double limit = entry.getValue();
            if (!pid.equals(winnerIdNow) && limit > bestLimit) {
                bestLimit = limit;
                bestProxyId = pid;
            }
        }

        if (bestProxyId == null) return; // No proxy agents to activate

        double currentBid = item.getCurrentHighestBid();
        double increment = Math.max(1.0, currentBid * 0.02); // 2% or Rs.1 minimum
        double counterBid = currentBid + increment;

        if (counterBid <= bestLimit) {
            // Proxy agent fires a counter-bid
            String proxyName = proxyNames.get(bestProxyId);
            String displaced = item.getHighestBidderName();

            item.setCurrentHighestBid(counterBid);
            item.setHighestBidderId(bestProxyId);
            item.setHighestBidderName(proxyName);

            Bid bid = new Bid(bestProxyId, proxyName, item.getId(), counterBid);
            bidHistory.get(item.getId()).add(bid);

            streamServer.broadcast(String.format(
                "[AUTO-BID] %s (proxy) instantly counter-bid %s with Rs.%.2f on '%s'!",
                proxyName, displaced, counterBid, item.getName()
            ));
        } else {
            // Proxy limit exhausted -- remove it
            item.removeProxyBid(bestProxyId);
            String proxyName = proxyNames.get(bestProxyId);
            streamServer.broadcast(String.format(
                "[AUTO-BID] %s's proxy limit reached (Rs.%.2f). No longer auto-bidding on '%s'.",
                proxyName, bestLimit, item.getName()
            ));
        }
    }

    // ================================================================
    //  Add New Auction Item (Admin Only)
    // ================================================================

    @Override
    public String addAuctionItem(String name, String description, double startingPrice,
                                  int durationMinutes, String bidderId) throws RemoteException {
        // Validate bidder
        String bidderName = bidders.get(bidderId);
        if (bidderName == null) {
            return "ERROR:You must be registered to add items.";
        }

        // Admin check
        if (!isAdmin(bidderId)) {
            return "ERROR:Only admin can add auction items.";
        }

        if (name == null || name.trim().isEmpty()) {
            return "ERROR:Item name cannot be empty.";
        }
        if (description == null || description.trim().isEmpty()) {
            return "ERROR:Item description cannot be empty.";
        }
        if (startingPrice <= 0) {
            return "ERROR:Starting price must be greater than 0.";
        }
        if (durationMinutes <= 0) {
            return "ERROR:Duration must be at least 1 minute.";
        }

        // Add the item
        synchronized (this) {
            LocalDateTime endTime = LocalDateTime.now().plusMinutes(durationMinutes);
            addItem(name.trim(), description.trim(), startingPrice, endTime);
            int itemId = nextItemId - 1; // ID of the just-added item

            System.out.printf("  * New item added by %s: '%s' (#%d) starting at Rs.%.2f for %d min%n",
                bidderName, name.trim(), itemId, startingPrice, durationMinutes);

            streamServer.broadcast(String.format(
                "NEW ITEM listed: '%s' (Starting Rs.%.2f, %d min) -- Go bid now!",
                name.trim(), startingPrice, durationMinutes
            ));

            return String.format("[OK] Item '%s' (#%d) added successfully! Auction runs for %d minutes.",
                name.trim(), itemId, durationMinutes);
        }
    }

    // ================================================================
    //  End Auction Early (Admin Only)
    // ================================================================

    @Override
    public String endAuctionEarly(int itemId, String bidderId) throws RemoteException {
        // Validate bidder
        String bidderName = bidders.get(bidderId);
        if (bidderName == null) {
            return "ERROR:You must be registered.";
        }

        // Admin check
        if (!isAdmin(bidderId)) {
            return "ERROR:Only admin can end auctions early.";
        }

        // Validate item
        AuctionItem item = items.get(itemId);
        if (item == null) {
            return "ERROR:Item #" + itemId + " does not exist.";
        }

        synchronized (item) {
            if (item.getStatus() == AuctionItem.Status.CLOSED) {
                return "ERROR:Item '" + item.getName() + "' is already closed.";
            }

            item.setStatus(AuctionItem.Status.CLOSED);

            String announcement;
            if (item.getHighestBidderName() != null) {
                announcement = String.format(
                    "AUCTION ENDED EARLY: '%s' -- Winner: %s with Rs.%.2f! Congratulations!",
                    item.getName(), item.getHighestBidderName(), item.getCurrentHighestBid()
                );
            } else {
                announcement = String.format(
                    "AUCTION ENDED EARLY: '%s' -- No bids were placed. Item unsold.",
                    item.getName()
                );
            }

            System.out.println("  * " + announcement);
            streamServer.broadcast(announcement);

            return "[OK] " + announcement;
        }
    }

    // ================================================================
    //  Won Auctions (Login Notification)
    // ================================================================

    @Override
    public List<AuctionItem> getWonAuctions(String bidderId) throws RemoteException {
        String bidderName = bidders.get(bidderId);
        if (bidderName == null) {
            return new ArrayList<>();
        }

        List<AuctionItem> won = new ArrayList<>();
        for (AuctionItem item : items.values()) {
            if (item.getStatus() == AuctionItem.Status.CLOSED
                && bidderName.equals(item.getHighestBidderName())) {
                won.add(item);
            }
        }
        return won;
    }

    // ================================================================
    //  Delete Auction Item (Admin Only)
    // ================================================================

    @Override
    public String deleteAuctionItem(int itemId, String bidderId) throws RemoteException {
        String bidderName = bidders.get(bidderId);
        if (bidderName == null) {
            return "ERROR:You must be registered.";
        }
        if (!isAdmin(bidderId)) {
            return "ERROR:Only admin can delete items.";
        }

        AuctionItem item = items.get(itemId);
        if (item == null) {
            return "ERROR:Item #" + itemId + " does not exist.";
        }

        String itemName = item.getName();
        items.remove(itemId);
        bidHistory.remove(itemId);

        System.out.println("  * Item deleted by admin: '" + itemName + "' (#" + itemId + ")");
        streamServer.broadcast("ITEM DELETED: '" + itemName + "' (#" + itemId + ") was removed by admin.");

        return "[OK] Item '" + itemName + "' (#" + itemId + ") has been deleted.";
    }

    // ================================================================
    //  Persistence & Timer Support
    // ================================================================

    /**
     * Exposes the items map for the AuctionTimer to iterate.
     */
    public ConcurrentHashMap<Integer, AuctionItem> getItemsMap() {
        return items;
    }

    /**
     * Saves all auction state to disk.
     * Called by the shutdown hook in AuctionServer.
     */
    public void saveState() {
        PersistenceManager.save(items, bidders, credentials, bidHistory, nextItemId);
    }
}
