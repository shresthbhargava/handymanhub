package com.handymanhub.marketplace.service;

import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.identity.User;

/**
 * Object-level authorization rules shared by services.
 *
 * A login (User) is linked to its Customer profile by email; there is no
 * foreign key between them yet. Comparing emails is the single place that
 * assumption lives, so it can be replaced by a user_id FK later.
 */
public final class Ownership {

    private Ownership() {}

    public static boolean isAdmin(User actor) {
        return actor != null && actor.getRole() == User.Role.ADMIN;
    }

    public static boolean owns(User actor, Customer customer) {
        return actor != null
                && customer != null
                && customer.getEmail() != null
                && customer.getEmail().equalsIgnoreCase(actor.getEmail());
    }
}
