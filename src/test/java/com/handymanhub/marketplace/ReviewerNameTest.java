package com.handymanhub.marketplace;

import com.handymanhub.marketplace.service.ReviewerName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReviewerNameTest {

    @Test
    void firstNameAndLastInitialOnly() {
        assertEquals("Meena S.", ReviewerName.of("Meena Sharma"));
        assertEquals("Meena S.", ReviewerName.of("  Meena   Kumari  Sharma "));
        assertEquals("मीना श.", ReviewerName.of("मीना शर्मा"));
    }

    @Test
    void aOneWordNameStaysAndNoNameIsNull() {
        assertEquals("Meena", ReviewerName.of("Meena"));
        assertNull(ReviewerName.of(null));
        assertNull(ReviewerName.of("   "));
    }
}
