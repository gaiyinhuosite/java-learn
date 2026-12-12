package io.github.gaiyinhuosite.orm.demo;

import io.github.gaiyinhuosite.orm.GenericRepository;
import io.github.gaiyinhuosite.orm.MiniSession;
import io.github.gaiyinhuosite.orm.PoolConfig;
import io.github.gaiyinhuosite.orm.PoolStats;
import io.github.gaiyinhuosite.orm.QueryBuilder;
import io.github.gaiyinhuosite.orm.SortDirection;

/**
 * Loads three books into whatever {@link PoolConfig#fromEnvironment()} points at. With no
 * environment variables that is an in-memory H2 database, empty on each run.
 */
public final class OrmDemo {

    public static void main(String[] args) {
        try (MiniSession session = MiniSession.open(PoolConfig.fromEnvironment())) {
            GenericRepository<Book, Long> books = session.repository(Book.class, Long.class);
            books.createTableIfNotExists();

            Book dune = books.insert(new Book(null, "Dune", "Herbert", Integer.valueOf(1965), Long.valueOf(899L), 4));
            books.insert(new Book(null, "Neuromancer", "Gibson", Integer.valueOf(1984), Long.valueOf(750L), 2));
            Book foundation = books.insert(
                    new Book(null, "Foundation", "Asimov", Integer.valueOf(1951), Long.valueOf(680L), 0));

            System.out.println("inserted Dune id=" + dune.getId());

            QueryBuilder classics = QueryBuilder.select(Book.class)
                    .whereLt("publishedYear", Integer.valueOf(1970))
                    .whereGt("priceCents", Long.valueOf(500L))
                    .orderBy("publishedYear", SortDirection.ASC);
            for (Book book : books.query(classics)) {
                System.out.println(book.getPublishedYear() + " " + book.getTitle() + " stock=" + book.getStock());
            }

            session.transactions().executeInTransaction(() -> {
                Book current = books.findById(dune.getId()).orElseThrow();
                current.setStock(Integer.valueOf(current.getStock().intValue() - 1));
                books.update(current);
                return null;
            });

            try {
                session.transactions().executeInTransaction(() -> {
                    Book current = books.findById(foundation.getId()).orElseThrow();
                    current.setPriceCents(Long.valueOf(1L));
                    books.update(current);
                    if (current.getStock().intValue() < 1) {
                        throw new IllegalStateException("Foundation is out of stock");
                    }
                    return null;
                });
            } catch (IllegalStateException rejected) {
                System.out.println("rejected: " + rejected.getMessage());
            }

            Book duneNow = books.findById(dune.getId()).orElseThrow();
            Book foundationNow = books.findById(foundation.getId()).orElseThrow();
            System.out.println("Dune stock=" + duneNow.getStock());
            System.out.println(
                    "Foundation stock=" + foundationNow.getStock() + " price=" + foundationNow.getPriceCents());
            System.out.println("count " + books.count());
            PoolStats stats = session.pool().stats();
            System.out.println("pool idle="
                    + stats.idle()
                    + " active="
                    + stats.active()
                    + " created="
                    + stats.totalCreated());
        }
    }
}
