package io.github.gaiyinhuosite.di.demo;

/** Stock that can be reserved. */
public interface Inventory {

    void reserve(String sku, int quantity);
}
