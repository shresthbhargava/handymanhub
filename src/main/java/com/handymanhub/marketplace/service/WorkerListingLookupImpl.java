package com.handymanhub.marketplace.service;

import com.handymanhub.identity.WorkerListingLookup;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.springframework.stereotype.Service;

@Service
public class WorkerListingLookupImpl implements WorkerListingLookup {

    private final WorkerRepository workerRepository;

    public WorkerListingLookupImpl(WorkerRepository workerRepository) {
        this.workerRepository = workerRepository;
    }

    @Override
    public boolean workerExists(Long workerId) {
        return workerId != null && workerRepository.existsById(workerId);
    }
}
