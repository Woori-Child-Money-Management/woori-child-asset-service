package com.woori.childasset.consent.api;

/** Data bundles of the BE2 Mock MyData API (consent.md §1). */
public enum DataType {
    /** Bank account list and deposit/withdrawal history. */
    BANK_TRANSACTION(Sector.BANK),
    /** Card list, statements and statement items (installments and cancellations included). */
    CARD_STATEMENT(Sector.CARD);

    private final Sector sector;

    DataType(Sector sector) {
        this.sector = sector;
    }

    public Sector sector() {
        return sector;
    }
}
