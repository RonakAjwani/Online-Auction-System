package common;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * RMI Remote interface for the Auction Service.
 * All methods declared here can be invoked remotely by clients
 * as if they were local function calls -- the core of Java RMI.
 */
public interface AuctionService extends Remote {

    /**
     * Register a new bidder with a display name and password.
     * @param name the display name of the bidder
     * @param password the password for authentication
     * @return a unique bidder ID (UUID-based), or "ERROR:..." on failure
     */
    String registerBidder(String name, String password) throws RemoteException;

    /**
     * Login an existing bidder by name and password.
     * @param name the registered display name
     * @param password the password used during registration
     * @return the bidder's ID if credentials match, or "ERROR:..." on failure
     */
    String loginBidder(String name, String password) throws RemoteException;

    /**
     * Check whether a bidder has admin privileges.
     * @param bidderId the bidder's ID
     * @return true if the bidder is an admin
     */
    boolean isAdmin(String bidderId) throws RemoteException;

    /**
     * Returns a snapshot list of all auction items (active + closed).
     */
    List<AuctionItem> getAuctionItems() throws RemoteException;

    /**
     * Returns the highest bid for the given item, or null if no bids yet.
     */
    Bid getHighestBid(int itemId) throws RemoteException;

    /**
     * Place a bid on an auction item.
     * The server will validate and synchronize this call.
     *
     * @param itemId   the item to bid on
     * @param bidderId the registered bidder's ID
     * @param amount   the bid amount
     * @return a result message (accepted / rejected / error)
     */
    String placeBid(int itemId, String bidderId, double amount) throws RemoteException;

    /**
     * Add a new auction item. Only admin users can call this.
     *
     * @param name            item name
     * @param description     item description
     * @param startingPrice   starting bid price
     * @param durationMinutes how many minutes the auction runs
     * @param bidderId        the authenticated bidder adding the item (must be admin)
     * @return a result message (success / error)
     */
    String addAuctionItem(String name, String description, double startingPrice,
                          int durationMinutes, String bidderId) throws RemoteException;

    /**
     * Returns the complete bid history for a given auction item.
     * Demonstrates transparent remote data access -- clients query
     * the full transactional history of a distributed object.
     *
     * @param itemId the auction item ID
     * @return list of all bids in chronological order, or empty list if none
     */
    List<Bid> getBidHistory(int itemId) throws RemoteException;

    /**
     * End an auction early. Admin only.
     * Immediately closes the item and broadcasts the winner.
     *
     * @param itemId   the item to close
     * @param bidderId the admin's bidder ID
     * @return result message (success / error)
     */
    String endAuctionEarly(int itemId, String bidderId) throws RemoteException;

    /**
     * Returns a list of closed auction items that the given bidder won.
     * Used to notify the winner on login.
     *
     * @param bidderId the bidder's ID
     * @return list of items won by this bidder (may be empty)
     */
    List<AuctionItem> getWonAuctions(String bidderId) throws RemoteException;

    /**
     * Delete an auction item. Admin only.
     *
     * @param itemId   the item to delete
     * @param bidderId the admin's bidder ID
     * @return result message (success / error)
     */
    String deleteAuctionItem(int itemId, String bidderId) throws RemoteException;

    /**
     * Set an automatic proxy bid for an item.
     * The server will automatically counter-bid on the user's behalf
     * whenever they are outbid, up to their specified maximum.
     * Demonstrates: Server-Side Delegation and Autonomous Agents.
     *
     * @param itemId     the item to proxy-bid on
     * @param bidderId   the bidder setting the proxy
     * @param maxAmount  the absolute maximum they are willing to pay
     * @return result message (accepted / error)
     */
    String setProxyBid(int itemId, String bidderId, double maxAmount) throws RemoteException;

    /**
     * Returns the server's current time in epoch milliseconds.
     * Clients use this to synchronize countdown timers against the
     * authoritative server clock, compensating for local clock drift.
     * Demonstrates: Physical Clock Synchronization in distributed systems.
     */
    long getServerTime() throws RemoteException;

    /**
     * Returns the TCP port of the Stream Server for live notifications.
     */
    int getStreamPort() throws RemoteException;
}
