package common;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Represents a single bid placed by a bidder on an auction item.
 * Implements Serializable for RMI parameter marshalling.
 */
public class Bid implements Serializable {
    private static final long serialVersionUID = 1L;

    private String bidderId;
    private String bidderName;
    private int itemId;
    private double amount;
    private LocalDateTime timestamp;

    public Bid(String bidderId, String bidderName, int itemId, double amount) {
        this.bidderId = bidderId;
        this.bidderName = bidderName;
        this.itemId = itemId;
        this.amount = amount;
        this.timestamp = LocalDateTime.now();
    }

    // -- Getters -------------------------------------------------------

    public String getBidderId() { return bidderId; }
    public String getBidderName() { return bidderName; }
    public int getItemId() { return itemId; }
    public double getAmount() { return amount; }
    public LocalDateTime getTimestamp() { return timestamp; }

    // -- Display -------------------------------------------------------

    @Override
    public String toString() {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss");
        return String.format(
            "  Bid { bidder=%s (%s), item=#%d, amount=Rs.%.2f, time=%s }",
            bidderName, bidderId, itemId, amount, timestamp.format(fmt)
        );
    }
}
