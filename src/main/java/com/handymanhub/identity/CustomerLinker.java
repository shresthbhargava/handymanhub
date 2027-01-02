package com.handymanhub.identity;

/**
 * What identity needs from the marketplace: the customer record for a login.
 *
 * Identity defines this interface and marketplace implements it, so identity
 * never depends on marketplace classes. Without it the two modules would depend
 * on each other (login creates customers; bookings use logins), and the module
 * boundaries could not be verified.
 */
public interface CustomerLinker {

    /** Returns the customer id for this login, creating the customer record on first use. */
    Long linkCustomer(User user);

    /** Gives this login's customer record the login's current name, if it has one. */
    void renameCustomer(User user);
}
