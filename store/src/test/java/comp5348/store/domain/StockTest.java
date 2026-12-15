package comp5348.store.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockTest {

    private Stock newStock(int available) {
        return new Stock(null, null, available);
    }

    @Test
    void reserveMovesAvailableToReserved() {
        Stock s = newStock(5);
        s.reserve(3);
        assertThat(s.getAvailable()).isEqualTo(2);
        assertThat(s.getReserved()).isEqualTo(3);
    }

    @Test
    void cannotReserveMoreThanAvailable() {
        Stock s = newStock(2);
        assertThatThrownBy(() -> s.reserve(3)).isInstanceOf(IllegalStateException.class);
        assertThat(s.getAvailable()).isEqualTo(2);
    }

    @Test
    void releaseReturnsReservedToAvailable() {
        Stock s = newStock(5);
        s.reserve(3);
        s.release(3);
        assertThat(s.getAvailable()).isEqualTo(5);
        assertThat(s.getReserved()).isZero();
    }

    @Test
    void finaliseRemovesReservedUnits() {
        Stock s = newStock(5);
        s.reserve(3);
        s.finalise(3);
        assertThat(s.getAvailable()).isEqualTo(2);
        assertThat(s.getReserved()).isZero();
    }
}
