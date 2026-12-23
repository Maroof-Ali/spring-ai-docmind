package org.example.docmind.guard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiMaskerTest {

    @Test
    void masksEmailsAndPhoneNumbers() {
        assertThat(PiiMasker.mask("Mail maya.lee@example.com or call +49 30 1234 5678 or 0171-1234567 or (555) 123-4567."))
                .isEqualTo("Mail [email] or call [phone] or [phone] or [phone].");
        assertThat(PiiMasker.mask("US: 555-123-4567")).isEqualTo("US: [phone]");
    }

    @Test
    void leavesTimesPricesAndDatesAlone() {
        String text = "Open 7:00 to 18:00, flat white 3.40 EUR, 25 days, since 2026-12-23, order 10 bags.";
        assertThat(PiiMasker.mask(text)).isEqualTo(text);
    }
}
