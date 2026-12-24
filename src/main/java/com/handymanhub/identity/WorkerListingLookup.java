package com.handymanhub.identity;

/**
 * What identity needs from the marketplace to link a worker login: whether the
 * worker listing exists. Defined here and implemented by marketplace, like
 * {@link CustomerLinker}, so identity never depends on marketplace classes.
 */
public interface WorkerListingLookup {

    boolean workerExists(Long workerId);
}
