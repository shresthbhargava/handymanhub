package com.handymanhub.marketplace.service;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.dto.response.AddressResponseDto;
import com.handymanhub.marketplace.model.CustomerAddress;
import com.handymanhub.marketplace.repository.CustomerAddressRepository;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A customer's saved addresses: at most five, and only their own. Another
 * customer's address answers like one that doesn't exist. Nothing of an
 * address is logged.
 */
@Service
public class CustomerAddressService {

    private static final Logger log = LoggerFactory.getLogger(CustomerAddressService.class);

    public static final int MAX_ADDRESSES = 5;
    public static final int LABEL_MAX = 40;
    public static final int ADDRESS_MIN = 5;
    public static final int ADDRESS_MAX = 300;
    private static final Pattern PINCODE = Pattern.compile("[1-9][0-9]{5}");

    private final CustomerAddressRepository addresses;
    private final CustomerRepository customers;
    private final Clock clock;

    public CustomerAddressService(CustomerAddressRepository addresses, CustomerRepository customers, Clock clock) {
        this.addresses = addresses;
        this.customers = customers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AddressResponseDto> list(User actor) {
        return addresses.findByCustomerIdOrderByIdAsc(customerOf(actor)).stream()
                .map(CustomerAddressService::toDto).toList();
    }

    @Transactional
    public AddressResponseDto create(User actor, String label, String addressText, String pincode) {
        Long customerId = customerOf(actor);
        Valid valid = validate(label, addressText, pincode);
        // Locked, so that two saves at once can't both make the sixth.
        customers.findByIdForUpdate(customerId);
        if (addresses.countByCustomerId(customerId) >= MAX_ADDRESSES) {
            throw new ConflictException("At most " + MAX_ADDRESSES + " saved addresses");
        }
        CustomerAddress saved = addresses.save(new CustomerAddress(customerId, valid.label(), valid.text(),
                valid.pincode(), now()));
        log.info("Address saved id={} customerId={}", saved.getId(), customerId);
        return toDto(saved);
    }

    @Transactional
    public AddressResponseDto update(User actor, Long id, String label, String addressText, String pincode) {
        CustomerAddress address = own(actor, id);
        Valid valid = validate(label, addressText, pincode);
        address.change(valid.label(), valid.text(), valid.pincode(), now());
        log.info("Address changed id={}", id);
        return toDto(addresses.save(address));
    }

    @Transactional
    public void delete(User actor, Long id) {
        addresses.delete(own(actor, id));
        log.info("Address deleted id={}", id);
    }

    private CustomerAddress own(User actor, Long id) {
        return addresses.findByIdAndCustomerId(id, customerOf(actor))
                .orElseThrow(() -> new ResourceNotFoundException("Address", id));
    }

    private Long customerOf(User actor) {
        return CustomerOf.id(customers, actor);
    }

    private record Valid(String label, String text, String pincode) {}

    private static Valid validate(String label, String addressText, String pincode) {
        String l = label == null ? "" : label.strip();
        String t = addressText == null ? "" : addressText.strip();
        String p = pincode == null ? "" : pincode.strip();
        if (l.isEmpty() || l.length() > LABEL_MAX) {
            throw new IllegalArgumentException("Label must be 1 to " + LABEL_MAX + " characters");
        }
        if (t.length() < ADDRESS_MIN || t.length() > ADDRESS_MAX) {
            throw new IllegalArgumentException("Address must be " + ADDRESS_MIN + " to " + ADDRESS_MAX + " characters");
        }
        if (!PINCODE.matcher(p).matches()) {
            throw new IllegalArgumentException("PIN code must be 6 digits");
        }
        return new Valid(l, t, p);
    }

    private java.time.Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    static AddressResponseDto toDto(CustomerAddress a) {
        return new AddressResponseDto(a.getId(), a.getLabel(), a.getAddressText(), a.getPincode(),
                a.getCreatedAt(), a.getUpdatedAt());
    }
}
