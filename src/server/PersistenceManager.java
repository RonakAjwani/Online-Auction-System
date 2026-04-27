package server;

import common.AuctionItem;
import common.Bid;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles saving and loading auction state to/from disk.
 *
 * Uses Java Serialization to persist:
 *   - All auction items (with their current bid state)
 *   - Bid history for each item
 *   - Registered bidders (id -> name)
 *   - Bidder credentials (name -> password hash)
 *   - Next item ID counter
 *
 * The server calls save() on shutdown (via shutdown hook) and
 * load() on startup to restore previous state.
 *
 * Demonstrates: State persistence in a distributed system.
 */
public class PersistenceManager {

    private static final String DATA_FILE = "auction_data.ser";

    /**
     * Container for all auction state that gets serialized.
     */
    public static class AuctionState implements Serializable {
        private static final long serialVersionUID = 2L;

        public HashMap<Integer, AuctionItem> items;
        public HashMap<String, String> bidders;           // id -> name
        public HashMap<String, String> credentials;       // name (lowercase) -> password hash
        public HashMap<Integer, List<Bid>> bidHistory;
        public int nextItemId;

        public AuctionState() {
            items = new HashMap<>();
            bidders = new HashMap<>();
            credentials = new HashMap<>();
            bidHistory = new HashMap<>();
            nextItemId = 1;
        }
    }

    /**
     * Save the current auction state to disk.
     *
     * @param items       current auction items
     * @param bidders     registered bidders (id -> name)
     * @param credentials bidder credentials (name -> password hash)
     * @param bidHistory  bid history per item
     * @param nextItemId  next item ID counter
     */
    public static void save(
            ConcurrentHashMap<Integer, AuctionItem> items,
            ConcurrentHashMap<String, String> bidders,
            ConcurrentHashMap<String, String> credentials,
            ConcurrentHashMap<Integer, List<Bid>> bidHistory,
            int nextItemId
    ) {
        AuctionState state = new AuctionState();
        state.items = new HashMap<>(items);
        state.bidders = new HashMap<>(bidders);
        state.credentials = new HashMap<>(credentials);
        state.nextItemId = nextItemId;

        // Deep copy bid history (synchronized lists -> regular lists for serialization)
        for (Map.Entry<Integer, List<Bid>> entry : bidHistory.entrySet()) {
            synchronized (entry.getValue()) {
                state.bidHistory.put(entry.getKey(), new ArrayList<>(entry.getValue()));
            }
        }

        try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(DATA_FILE))) {
            oos.writeObject(state);
            System.out.println("  * Auction state saved to " + DATA_FILE);
        } catch (IOException e) {
            System.err.println("  [ERROR] Failed to save auction state: " + e.getMessage());
        }
    }

    /**
     * Load auction state from disk, if a save file exists.
     *
     * @return the loaded state, or null if no save file found
     */
    public static AuctionState load() {
        File file = new File(DATA_FILE);
        if (!file.exists()) {
            System.out.println("  * No saved state found. Starting fresh.");
            return null;
        }

        try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(file))) {
            AuctionState state = (AuctionState) ois.readObject();
            System.out.println("  * Loaded saved state from " + DATA_FILE);
            System.out.println("    -> " + state.items.size() + " items, "
                + state.bidders.size() + " bidders, "
                + state.credentials.size() + " accounts");
            return state;
        } catch (IOException | ClassNotFoundException e) {
            System.err.println("  [ERROR] Failed to load auction state: " + e.getMessage());
            System.out.println("  * Starting fresh due to corrupted save file.");
            return null;
        }
    }

    /**
     * Checks if a save file exists.
     */
    public static boolean hasSavedState() {
        return new File(DATA_FILE).exists();
    }
}
