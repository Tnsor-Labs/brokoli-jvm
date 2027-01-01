package dev.brokoli.bundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ClassVersionsTest {

    private static final int JAVA_17 = 61;
    private static final int JAVA_21 = 65;
    private static final int JAVA_25 = 69;

    @ParameterizedTest
    @CsvSource({"62, >=18", "65, >=21", "69, >=25", "143, >=99"})
    void requiresTheJavaAClassIsCompiledForWhenItIsNewerThan17(int major, String requires) {
        assertThat(ClassVersions.requires(List.of(classFile("com/example/T.class", major)))).hasValue(requires);
    }

    @ParameterizedTest
    @CsvSource({"52", "55", "61"})
    void requiresNothingForJava17OrOlder(int major) {
        assertThat(ClassVersions.requires(List.of(classFile("com/example/T.class", major)))).isEmpty();
    }

    @Test
    void requiresTheNewestJavaOfTheClassesInAnyOrder() {
        List<BundleFile> files = List.of(classFile("A.class", JAVA_17), classFile("com/example/B.class", JAVA_25),
                classFile("com/example/C.class", JAVA_21));

        assertThat(ClassVersions.requires(files)).hasValue(">=25");
    }

    @Test
    void leavesOutTheClassesOfADependency() throws IOException {
        ByteArrayOutputStream jar = new ByteArrayOutputStream();
        try (JarOutputStream entries = new JarOutputStream(jar)) {
            entries.putNextEntry(new JarEntry("com/example/T.class"));
            entries.write(header(JAVA_25));
        }

        assertThat(ClassVersions.requires(List.of(classFile("com/example/T.class", JAVA_17),
                new BundleFile("lib/dep-1.0.jar", jar.toByteArray())))).isEmpty();
    }

    @Test
    void leavesOutTheClassesThatJavaReadsOnlyInAJar() {
        assertThat(ClassVersions.requires(List.of(
                classFile("META-INF/versions/25/com/example/T.class", JAVA_25),
                classFile("com/example/T.class", JAVA_21)))).hasValue(">=21");
    }

    @ParameterizedTest
    @ValueSource(strings = {"META-INF/T.class", "META-INF/versionsOf/T.class", "com/META-INF/versions/25/T.class"})
    void countsTheClassesInEveryOtherDirectory(String path) {
        assertThat(ClassVersions.requires(List.of(classFile(path, JAVA_25)))).hasValue(">=25");
    }

    @Test
    void leavesOutFilesThatAreNoClass() {
        assertThat(ClassVersions.requires(List.of(
                new BundleFile("data.bin", header(JAVA_25)),
                new BundleFile("Cut.class", Arrays.copyOf(header(JAVA_25), 7)),
                new BundleFile("Empty.class", new byte[0]),
                new BundleFile("Text.class", new byte[] {'n', 'o', 't', ' ', 'o', 'n', 'e', '!', '!'})))).isEmpty();
    }

    @Test
    void readsTheVersionOfARealClass() throws IOException {
        byte[] body;
        try (InputStream compiled = Object.class.getResourceAsStream("Object.class")) {
            body = compiled.readAllBytes();
        }
        int running = Runtime.version().feature();

        assertThat(ClassVersions.requires(List.of(new BundleFile("Object.class", body))))
                .isEqualTo(running > 17 ? Optional.of(">=" + running) : Optional.empty());
    }

    private static BundleFile classFile(String path, int major) {
        return new BundleFile(path, header(major));
    }

    private static byte[] header(int major) {
        return ByteBuffer.allocate(10).putInt(0xCAFEBABE).putShort((short) 0).putShort((short) major).array();
    }
}
