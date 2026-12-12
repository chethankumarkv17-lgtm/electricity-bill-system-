package model;

import java.math.BigDecimal;

/**
 * Represents one slab in the electricity tariff schedule.
 */
public class Tariff {
    private final int slabLimit; // Integer.MAX_VALUE for the top/unlimited slab
    private final BigDecimal rate;

    public Tariff(int slabLimit, BigDecimal rate) {
        this.slabLimit = slabLimit;
        this.rate = rate;
    }

    public int getSlabLimit() {
        return slabLimit;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public boolean isUnlimited() {
        return slabLimit == Integer.MAX_VALUE;
    }
}
