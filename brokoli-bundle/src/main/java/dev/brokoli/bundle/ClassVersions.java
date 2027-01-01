package dev.brokoli.bundle;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;

final class ClassVersions {

    private static final int MIN_JAVA_VERSION = 17;
    private static final String CLASS_FILE = ".class";
    private static final String READ_ONLY_IN_A_JAR = "META-INF/versions/";
    private static final int MAGIC = 0xCAFEBABE;
    private static final int MAJOR_VERSION = 6;
    private static final int HEADER_LENGTH = 8;
    private static final int MAJOR_VERSION_BEFORE_JAVA_1 = 44;

    private ClassVersions() {
    }

    static Optional<String> requires(List<BundleFile> files) {
        int java = files.stream()
                .filter(file -> file.path().endsWith(CLASS_FILE) && !file.path().startsWith(READ_ONLY_IN_A_JAR))
                .mapToInt(file -> javaOf(file.body()))
                .max()
                .orElse(0);
        return java > MIN_JAVA_VERSION ? Optional.of(">=" + java) : Optional.empty();
    }

    private static int javaOf(byte[] body) {
        if (body.length < HEADER_LENGTH) {
            return 0;
        }
        ByteBuffer header = ByteBuffer.wrap(body);
        return header.getInt() == MAGIC
                ? Short.toUnsignedInt(header.getShort(MAJOR_VERSION)) - MAJOR_VERSION_BEFORE_JAVA_1
                : 0;
    }
}
