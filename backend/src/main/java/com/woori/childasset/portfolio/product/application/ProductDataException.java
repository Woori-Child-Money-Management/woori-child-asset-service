package com.woori.childasset.portfolio.product.application;

public class ProductDataException extends RuntimeException {

    public ProductDataException(String message) {
        super(message);
    }

    public ProductDataException(String message, Throwable cause) {
        super(message, cause);
    }
}
