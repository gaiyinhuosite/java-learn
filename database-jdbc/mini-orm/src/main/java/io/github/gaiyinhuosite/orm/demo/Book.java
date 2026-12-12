package io.github.gaiyinhuosite.orm.demo;

import io.github.gaiyinhuosite.orm.Column;
import io.github.gaiyinhuosite.orm.Id;
import io.github.gaiyinhuosite.orm.Table;

/** A bookstore row. Price is cents, not a binary floating-point amount. */
@Table(name = "books")
public class Book {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "author", nullable = false)
    private String author;

    @Column(name = "published_year", nullable = false)
    private Integer publishedYear;

    @Column(name = "price_cents", nullable = false)
    private Long priceCents;

    @Column(name = "stock", nullable = false)
    private Integer stock;

    public Book() {}

    public Book(Long id, String title, String author, Integer publishedYear, Long priceCents, Integer stock) {
        this.id = id;
        this.title = title;
        this.author = author;
        this.publishedYear = publishedYear;
        this.priceCents = priceCents;
        this.stock = stock;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getAuthor() {
        return author;
    }

    public Integer getPublishedYear() {
        return publishedYear;
    }

    public Long getPriceCents() {
        return priceCents;
    }

    public void setPriceCents(Long priceCents) {
        this.priceCents = priceCents;
    }

    public Integer getStock() {
        return stock;
    }

    public void setStock(Integer stock) {
        this.stock = stock;
    }
}
