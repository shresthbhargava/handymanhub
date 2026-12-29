package com.handymanhub.marketplace.repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * The parameters for a list query's {@code AND (:noLinked = true OR w.id NOT IN :linked)}.
 * {@code IN ()} is not valid SQL, so an empty set is passed as {@code noLinked}
 * with a placeholder id that no row has.
 */
final class LinkedListings {

    private static final List<Long> NONE = List.of(-1L);

    private LinkedListings() {
    }

    static boolean none(Set<Long> linked) {
        return linked.isEmpty();
    }

    static Collection<Long> inClause(Set<Long> linked) {
        return linked.isEmpty() ? NONE : linked;
    }
}
