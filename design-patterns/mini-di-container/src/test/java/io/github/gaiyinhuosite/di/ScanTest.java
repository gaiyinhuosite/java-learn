package io.github.gaiyinhuosite.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.di.scanfixture.AbstractBox;
import io.github.gaiyinhuosite.di.scanfixture.CatalogApi;
import io.github.gaiyinhuosite.di.scanfixture.ConstructCount;
import io.github.gaiyinhuosite.di.scanfixture.InMemoryCatalog;
import io.github.gaiyinhuosite.di.scanfixture.Kept;
import io.github.gaiyinhuosite.di.scanfixture.Kind;
import io.github.gaiyinhuosite.di.scanfixture.Marker;
import io.github.gaiyinhuosite.di.scanfixture.NotAComponent;
import io.github.gaiyinhuosite.di.scanfixture.Outer;
import io.github.gaiyinhuosite.di.scanfixture.Shipping;
import io.github.gaiyinhuosite.di.scanfixture.Store;
import io.github.gaiyinhuosite.di.scanfixture.nested.NestedPart;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

class ScanTest {

    @Test
    void scanRegistersComponentsQualifiersAndNestedTypes() {
        ConstructCount.CONSTRUCTIONS.set(0);
        try (MiniContainer container = new MiniContainer()) {
            container.scan("io.github.gaiyinhuosite.di.scanfixture");

            assertEquals(0, ConstructCount.CONSTRUCTIONS.get());
            assertEquals("memory", container.get(CatalogApi.class).name());
            assertSame(container.get(CatalogApi.class), container.get(InMemoryCatalog.class));
            assertEquals("fast", container.get(Shipping.class, "fast").mode());
            assertEquals("slow", container.get(Shipping.class, "slow").mode());
            AmbiguousBindingException ambiguous = assertThrows(
                    AmbiguousBindingException.class, () -> container.get(Shipping.class));
            assertEquals(List.of("FastShipping#fast", "SlowShipping#slow"), ambiguous.candidates());

            assertEquals("local", container.get(Store.class, "local").id());
            assertEquals("remote", container.get(Store.class, "remote").id());
            assertEquals("kept", container.get(Marker.class, "kept").id());
            assertSame(container.get(Marker.class), container.get(Kept.class));
            assertThrows(MissingBindingException.class, () -> container.get(Marker.class, "ignored"));

            assertEquals("nested", container.get(NestedPart.class).value());
            assertEquals(0, ConstructCount.CONSTRUCTIONS.get());
            container.get(ConstructCount.class);
            container.get(ConstructCount.class);
            assertEquals(1, ConstructCount.CONSTRUCTIONS.get());

            assertMissing(container, NotAComponent.class);
            assertMissing(container, AbstractBox.class);
            assertMissing(container, Kind.class);
            assertMissing(container, Outer.Inner.class);
        }
    }

    @Test
    void scanningTheSamePackageTwiceIsRejected() {
        MiniContainer container = new MiniContainer();
        container.scan("io.github.gaiyinhuosite.di.scanfixture");

        ContainerException ex = assertThrows(
                ContainerException.class, () -> container.scan("io.github.gaiyinhuosite.di.scanfixture"));
        assertTrue(ex.getMessage().contains("already registered"));
    }

    @Test
    void blankPackageIsRejected() {
        MiniContainer container = new MiniContainer();
        assertThrows(ContainerException.class, () -> container.scan(" "));
    }

    @Test
    void scansComponentsPackagedInAJar() throws Exception {
        Path root = Files.createTempDirectory("mini-di-jar");
        Path source = root.resolve("src/scanjar/JarBox.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, """
                package scanjar;
                import io.github.gaiyinhuosite.di.annotation.Component;
                @Component
                public class JarBox {
                    public String id() { return "jar"; }
                }
                """);
        Path classes = root.resolve("classes");
        Files.createDirectories(classes);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler);
        int compiled = compiler.run(
                null,
                null,
                null,
                "-classpath",
                System.getProperty("java.class.path"),
                "-encoding",
                "UTF-8",
                "-d",
                classes.toString(),
                source.toString());
        assertEquals(0, compiled);

        Path jar = root.resolve("boxes.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("scanjar/"));
            out.closeEntry();
            out.putNextEntry(new JarEntry("scanjar/JarBox.class"));
            Files.copy(classes.resolve("scanjar/JarBox.class"), out);
            out.closeEntry();
        }

        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, getClass().getClassLoader())) {
            Thread.currentThread().setContextClassLoader(loader);
            try (MiniContainer container = new MiniContainer()) {
                container.scan("scanjar");
                Class<?> type = loader.loadClass("scanjar.JarBox");
                Object box = container.get(type);
                Method id = type.getMethod("id");
                assertEquals("jar", id.invoke(box));
            }
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private static void assertMissing(MiniContainer container, Class<?> type) {
        assertThrows(MissingBindingException.class, () -> container.get(type));
    }
}
