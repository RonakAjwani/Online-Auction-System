package server;

import common.AuctionItem;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Background timer that automatically closes expired auction items.
 *
 * Runs as a daemon thread, checking every 5 seconds whether any ACTIVE
 * item's endTime has passed. When an item expires, it is marked CLOSED
 * and the winner (if any) is announced via the stream broadcast.
 *
 * Demonstrates: Scheduled background tasks in a distributed system.
 */
public class AuctionTimer {

    private static final long CHECK_INTERVAL_MS = 5000; // Check every 5 seconds

    private final ConcurrentHashMap<Integer, AuctionItem> items;
    private final StreamServer streamServer;
    private volatile boolean running = true;

    public AuctionTimer(ConcurrentHashMap<Integer, AuctionItem> items, StreamServer streamServer) {
        this.items = items;
        this.streamServer = streamServer;
    }

    /**
     * Starts the timer in a background daemon thread.
     */
    public void start() {
        Thread timerThread = new Thread(() -> {
            System.out.println("  * Auction Timer started (checking every " + (CHECK_INTERVAL_MS / 1000) + "s)");

            while (running) {
                try {
                    Thread.sleep(CHECK_INTERVAL_MS);
                    checkExpiredItems();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
        timerThread.setDaemon(true);
        timerThread.setName("AuctionTimer");
        timerThread.start();
    }

    /**
     * Checks all items and closes any that have passed their endTime.
     * Uses synchronized(item) to prevent race conditions with placeBid().
     */
    private void checkExpiredItems() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();

        for (Map.Entry<Integer, AuctionItem> entry : items.entrySet()) {
            AuctionItem item = entry.getValue();

            // Only check ACTIVE items
            if (item.getStatus() != AuctionItem.Status.ACTIVE) {
                continue;
            }

            // Fine-grained lock -- same lock used by placeBid()
            synchronized (item) {
                // Double-check inside the lock (another thread may have closed it)
                if (item.getStatus() != AuctionItem.Status.ACTIVE) {
                    continue;
                }

                if (now.isAfter(item.getEndTime())) {
                    item.setStatus(AuctionItem.Status.CLOSED);

                    String announcement;
                    if (item.getHighestBidderName() != null) {
                        announcement = String.format(
                                "AUCTION ENDED: '%s' -- Winner: %s with Rs.%.2f! Congratulations!",
                                item.getName(), item.getHighestBidderName(), item.getCurrentHighestBid());
                    } else {
                        announcement = String.format(
                                "AUCTION ENDED: '%s' -- No bids were placed. Item unsold.",
                                item.getName());
                    }

                    System.out.println("  * " + announcement);
                    streamServer.broadcast(announcement);
                }
            }
        }
    }

    /**
     * Stops the timer gracefully.
     */
    public void stop() {
        running = false;
    }
}
