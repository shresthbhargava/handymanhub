package com.handymanhub.marketplace.service;

import com.handymanhub.marketplace.dto.response.WorkerResponseDto;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.ContractorRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class WorkerService {

    private static final Logger log = LoggerFactory.getLogger(WorkerService.class);

    private final WorkerRepository workerRepository;
    private final ContractorRepository contractorRepository;
    private final ListingVisibility visibility;

    public WorkerService(WorkerRepository workerRepository,
                         ContractorRepository contractorRepository,
                         ListingVisibility visibility) {
        this.workerRepository = workerRepository;
        this.contractorRepository = contractorRepository;
        this.visibility = visibility;
    }

    // ─── Single-resource operations ────────────────────────────

    @Transactional(readOnly = true)
    public Worker getById(Long id) {
        log.debug("Fetching worker id={}", id);
        return visibility.publicListing(id);
    }

    @Transactional
    public Worker create(String name, String phone, String pincode,
                         BigDecimal dailyRate, Long contractorId) {
        log.info("Creating worker phone={}", phone);

        if (workerRepository.existsByPhone(phone)) {
            throw phoneTaken(phone);
        }

        Contractor contractor = null;
        if (contractorId != null) {
            contractor = contractorRepository.findById(contractorId)
                    .orElseThrow(() -> new ResourceNotFoundException("Contractor", contractorId));
        }

        Worker worker = Worker.builder()
                .name(name)
                .phone(phone)
                .pincode(pincode)
                .dailyRate(dailyRate)
                .available(true)
                .contractor(contractor)
                .build();

        Worker saved = savePhoneChecked(worker);
        log.info("Worker created id={} contractorId={}", saved.getId(), contractorId);
        return saved;
    }

    @Transactional
    public Worker update(Long id, String name, String phone,
                         String pincode, BigDecimal dailyRate, Long contractorId) {
        log.info("Updating worker id={}", id);
        Worker worker = workerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Worker", id));
        // Before the setters: a query run after them would flush the clash first.
        if (workerRepository.existsByPhoneAndIdNot(phone, id)) {
            throw phoneTaken(phone);
        }

        worker.setName(name);
        worker.setPhone(phone);
        worker.setPincode(pincode);
        worker.setDailyRate(dailyRate);

        if (contractorId != null) {
            Contractor contractor = contractorRepository.findById(contractorId)
                    .orElseThrow(() -> new ResourceNotFoundException("Contractor", contractorId));
            worker.setContractor(contractor);
        } else {
            worker.setContractor(null);
        }

        return savePhoneChecked(worker);
    }

    @Transactional
    public Worker setDailyRate(Long id, BigDecimal dailyRate) {
        Worker worker = workerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Worker", id));
        worker.setDailyRate(dailyRate);
        log.info("Worker id={} daily rate set", id);
        return workerRepository.save(worker);
    }

    @Transactional
    public Worker toggleAvailability(Long id) {
        log.info("Toggling availability for worker id={}", id);
        Worker worker = workerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Worker", id));

        worker.setAvailable(!worker.getAvailable());
        log.info("Worker id={} availability is now {}", id, worker.getAvailable());
        return workerRepository.save(worker);
    }

    @Transactional
    public void delete(Long id) {
        log.info("Deleting worker id={}", id);
        Worker worker = workerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Worker", id));
        workerRepository.delete(worker);
        log.info("Worker id={} deleted", id);
    }

    // Another request can take the phone between the check and the write. The
    // request is validated, so the unique phone is what can fail here.
    private Worker savePhoneChecked(Worker worker) {
        try {
            return workerRepository.saveAndFlush(worker);
        } catch (DataIntegrityViolationException e) {
            throw phoneTaken(worker.getPhone());
        }
    }

    private static ConflictException phoneTaken(String phone) {
        return new ConflictException("Phone already registered: " + phone);
    }

    // ─── Paginated queries ─────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<Worker> getAllFiltered(Boolean available, String pincode, Pageable pageable) {
        return workerRepository.findAllFiltered(available, pincode, visibility.hiddenFromCaller(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<Worker> getAvailableByPincodePaged(String pincode, Pageable pageable) {
        return workerRepository.findAvailableByPincode(pincode, visibility.hiddenFromCaller(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<Worker> getByContractorPaged(Long contractorId, Pageable pageable) {
        return workerRepository.findByContractor(contractorId, visibility.hiddenFromCaller(), pageable);
    }
}