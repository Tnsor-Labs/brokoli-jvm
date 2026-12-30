package dev.brokoli.bundle;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

record Manifest(String name, String interfaceDigest, String sourceDigest, String builder, List<Payload> payloads,
        List<FileEntry> files) {

    Manifest {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(interfaceDigest, "interfaceDigest");
        Objects.requireNonNull(sourceDigest, "sourceDigest");
        payloads = List.copyOf(payloads);
        files = List.copyOf(files);
    }

    record Payload(String id, String runtime, Optional<String> requires, String os, String arch, String module,
            String symbol, String effects, String payloadDigest) {

        static final String JVM_ID = "jvm-any";
        static final String JVM_RUNTIME = "jvm";
        static final String ANY = "any";

        Payload {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(runtime, "runtime");
            Objects.requireNonNull(requires, "requires");
            Objects.requireNonNull(os, "os");
            Objects.requireNonNull(arch, "arch");
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(effects, "effects");
            Objects.requireNonNull(payloadDigest, "payloadDigest");
        }

        static Payload jvm(Optional<String> requires, String module, String symbol, String effects,
                String payloadDigest) {
            return new Payload(JVM_ID, JVM_RUNTIME, requires, ANY, ANY, module, symbol, effects, payloadDigest);
        }
    }

    record FileEntry(String path, long size, String sha256) {

        FileEntry {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(sha256, "sha256");
        }

        static FileEntry of(BundleFile file) {
            return new FileEntry(file.path(), file.body().length, file.sha256());
        }
    }
}
