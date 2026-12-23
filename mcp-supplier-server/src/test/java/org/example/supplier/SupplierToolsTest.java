package org.example.supplier;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SupplierToolsTest {

    private final SupplierTools tools = new SupplierTools();

    @Test
    void checksStockIgnoringCase() {
        assertThat(tools.checkStock(" Decaf ").bags()).isEqualTo(6);
    }

    @Test
    void unknownProductIsAClearError() {
        assertThatThrownBy(() -> tools.checkStock("tea")).hasMessageContaining("Unknown product");
    }
}
