package io.github.gaiyinhuosite.orm;

/** Shared fixture. {@code order} is a reserved word and must be quoted. {@code scratch} is not a column. */
@Table(name = "notes")
final class Note {

    @Id
    @Column(name = "id", nullable = false)
    Long id;

    @Column(name = "body", nullable = false)
    String body;

    @Column(name = "rank", nullable = false)
    int rank;

    @Column(name = "sku", nullable = false, unique = true)
    String sku;

    @Column(name = "order", nullable = false)
    int position;

    @Column(name = "remark", nullable = true)
    String remark;

    String scratch;

    Note() {}

    Note(Long id, String body, int rank, String sku, int position) {
        this.id = id;
        this.body = body;
        this.rank = rank;
        this.sku = sku;
        this.position = position;
    }

    static Note note(String body, String sku) {
        return new Note(null, body, 1, sku, 1);
    }
}
