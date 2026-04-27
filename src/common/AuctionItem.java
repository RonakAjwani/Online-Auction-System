package common;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * Represents an auction item with its current state.
 * Implements Serializable so it can be marshalled across RMI calls.
 */
public class AuctionItem implements Serializable {
    private static final long serialVersionUID = 2L;

    public enum Status { ACTIVE, CLOSED }

    private int id;
    private String name;
    private String description;
    private double startingPrice;
    private double currentHighestBid;
    private String highestBidderId;
    private String highestBidderName;
    private LocalDateTime endTime;
    private Status status;

    // Proxy bidding: bidderId -> max amount they will auto-bid up to
    private Map<String, Double> proxyBidLimits = new HashMap<>();
    // Proxy bidding: bidderId -> display name (for broadcast messages)
    private Map<String, String> proxyBidderNames = new HashMap<>();

    public AuctionItem(int id, String name, String description, double startingPrice, LocalDateTime endTime) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.startingPrice = startingPrice;
        this.currentHighestBid = 0.0;
        this.highestBidderId = null;
        this.highestBidderName = null;
        this.endTime = endTime;
        this.status = Status.ACTIVE;
    }

    // -- Getters -------------------------------------------------------

    public int getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public double getStartingPrice() { return startingPrice; }
    public double getCurrentHighestBid() { return currentHighestBid; }
    public String getHighestBidderId() { return highestBidderId; }
    public String getHighestBidderName() { return highestBidderName; }
    public LocalDateTime getEndTime() { return endTime; }
    public Status getStatus() { return status; }

    // -- Setters -------------------------------------------------------

    public void setCurrentHighestBid(double currentHighestBid) {
        this.currentHighestBid = currentHighestBid;
    }

    public void setHighestBidderId(String highestBidderId) {
        this.highestBidderId = highestBidderId;
    }

    public void setHighestBidderName(String highestBidderName) {
        this.highestBidderName = highestBidderName;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    // -- Proxy Bid Accessors -------------------------------------------

    /** Registers or updates a proxy bid for a bidder. */
    public void setProxyBid(String bidderId, String bidderName, double maxAmount) {
        proxyBidLimits.put(bidderId, maxAmount);
        proxyBidderNames.put(bidderId, bidderName);
    }

    /** Removes a proxy bid (e.g., after the bidder wins or their limit is exhausted). */
    public void removeProxyBid(String bidderId) {
        proxyBidLimits.remove(bidderId);
        proxyBidderNames.remove(bidderId);
    }

    public Map<String, Double> getProxyBidLimits() { return proxyBidLimits; }
    public Map<String, String> getProxyBidderNames() { return proxyBidderNames; }

    /** Lazily initialize proxy maps for items deserialized from old .ser files. */
    public void ensureProxyMaps() {
        if (proxyBidLimits == null) proxyBidLimits = new HashMap<>();
        if (proxyBidderNames == null) proxyBidderNames = new HashMap<>();
    }

    // -- Display -------------------------------------------------------

    @Override
    public String toString() {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm");
        String bidInfo = currentHighestBid > 0
            ? String.format("Rs.%.2f by %s", currentHighestBid, highestBidderName)
            : "No bids yet";
        return String.format(
            "  +-- Item #%d -------------------------------------------+\n" +
            "  |  Name        : %s\n" +
            "  |  Description : %s\n" +
            "  |  Starting Rs.: %.2f\n" +
            "  |  Highest Bid : %s\n" +
            "  |  Ends At     : %s\n" +
            "  |  Status      : %s\n" +
            "  +------------------------------------------------------+",
            id, name, description, startingPrice, bidInfo,
            endTime.format(fmt), status
        );
    }
}
