package io.github.gaiyinhuosite.di;

import io.github.gaiyinhuosite.di.annotation.Component;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Finds {@link Component} classes under a package by walking {@code file:} and {@code jar:}
 * entries. The same binary name is returned once even when it shows up on several classpath roots.
 * Abstract types, enums, and non-static member classes are skipped.
 */
final class ClasspathScanner {

    private ClasspathScanner() {
    }

    static List<Class<?>> components(String basePackage) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = ClasspathScanner.class.getClassLoader();
        }
        String resource = basePackage.replace('.', '/');
        Enumeration<URL> resources;
        try {
            resources = loader.getResources(resource);
        } catch (IOException ex) {
            throw new ContainerException("Cannot scan " + basePackage, ex);
        }
        List<Class<?>> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        while (resources.hasMoreElements()) {
            URL url = resources.nextElement();
            if ("file".equals(url.getProtocol())) {
                scanDirectory(url, basePackage, loader, seen, found);
            } else if ("jar".equals(url.getProtocol())) {
                scanJar(url, resource, loader, seen, found);
            }
        }
        return List.copyOf(found);
    }

    private static void scanDirectory(
            URL url, String basePackage, ClassLoader loader, Set<String> seen, List<Class<?>> found) {
        Path root;
        try {
            root = Path.of(url.toURI());
        } catch (java.net.URISyntaxException ex) {
            throw new ContainerException("Cannot read " + url, ex);
        }
        if (!Files.isDirectory(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            for (Path file : walk.toList()) {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (!relative.endsWith(".class")) {
                    continue;
                }
                String binary = relative.substring(0, relative.length() - ".class".length()).replace('/', '.');
                consider(basePackage + "." + binary, loader, seen, found);
            }
        } catch (IOException ex) {
            throw new ContainerException("Cannot read " + url, ex);
        }
    }

    private static void scanJar(
            URL url, String prefix, ClassLoader loader, Set<String> seen, List<Class<?>> found) {
        try {
            URLConnection connection = url.openConnection();
            if (!(connection instanceof JarURLConnection jarConnection)) {
                throw new ContainerException("Cannot read " + url);
            }
            jarConnection.setUseCaches(false);
            try (JarFile jar = jarConnection.getJarFile()) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !name.endsWith(".class") || !name.startsWith(prefix)) {
                        continue;
                    }
                    if (name.length() == prefix.length() || name.charAt(prefix.length()) != '/') {
                        continue;
                    }
                    String className = name.substring(0, name.length() - ".class".length()).replace('/', '.');
                    consider(className, loader, seen, found);
                }
            }
        } catch (IOException ex) {
            throw new ContainerException("Cannot read " + url, ex);
        }
    }

    private static void consider(String className, ClassLoader loader, Set<String> seen, List<Class<?>> found) {
        if (className.endsWith(".package-info") || className.endsWith(".module-info")) {
            return;
        }
        if (!seen.add(className)) {
            return;
        }
        Class<?> type;
        try {
            type = Class.forName(className, false, loader);
        } catch (ClassNotFoundException | LinkageError ex) {
            throw new ContainerException("Cannot load " + className, ex);
        }
        if (!type.isAnnotationPresent(Component.class) || !isInstantiable(type)) {
            return;
        }
        found.add(type);
    }

    private static boolean isInstantiable(Class<?> type) {
        if (type.isInterface() || type.isAnnotation() || type.isEnum() || type.isArray()) {
            return false;
        }
        if (Modifier.isAbstract(type.getModifiers())) {
            return false;
        }
        if (type.isLocalClass() || type.isAnonymousClass()) {
            return false;
        }
        return !type.isMemberClass() || Modifier.isStatic(type.getModifiers());
    }
}
