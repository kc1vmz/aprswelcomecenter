import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipInputStream;

/** Runs using Java source-file mode, without Python, PowerShell, or Linux build tools. */
public class VerifyDeb {
    record Entry(byte[] bytes, int mode) {}

    public static void main(String[] args) throws Exception {
        byte[] archive = Files.readAllBytes(Path.of(args[0]));
        require(text(archive, 0, 8).equals("!<arch>\n"), "Not a Debian ar archive");
        Map<String, byte[]> members = new LinkedHashMap<>();
        for (int offset = 8; offset < archive.length;) {
            require(offset + 60 <= archive.length, "Truncated ar header");
            String name = text(archive, offset, 16).trim().replaceAll("/$", "");
            int length = Integer.parseInt(text(archive, offset + 48, 10).trim());
            require(length >= 0 && offset + 60L + length <= archive.length, "Truncated ar member");
            require(members.put(name, Arrays.copyOfRange(archive, offset + 60, offset + 60 + length)) == null, "Duplicate ar member");
            offset += 60 + length + length % 2;
        }
        require(members.keySet().equals(new LinkedHashSet<>(Arrays.asList("debian-binary", "control.tar.gz", "data.tar.gz"))), "Unexpected Debian members");
        require(new String(members.get("debian-binary"), StandardCharsets.US_ASCII).equals("2.0\n"), "Wrong Debian format version");
        Map<String, Entry> control = tar(members.get("control.tar.gz"));
        Map<String, Entry> data = tar(members.get("data.tar.gz"));
        String metadata = content(control, "control");
        require(metadata.contains("Package: aprs-welcome-center\n"), "Package name mismatch");
        require(metadata.contains("Version: " + args[1] + "\n"), "Package version mismatch");
        require(metadata.contains("Architecture: all\n"), "Architecture mismatch");
        require(metadata.contains("John Rokicki KC1VMZ <kc1vmz@gmail.com>"), "Maintainer mismatch");
        require(metadata.contains("java21-runtime-headless"), "Missing Java dependency");
        for (String script : Arrays.asList("config", "preinst", "postinst", "prerm", "postrm")) {
            require(control.get(script) != null && control.get(script).mode() == 0755, "Incorrect executable mode: " + script);
            require(content(control, script).startsWith("#!/bin/sh\n"), "Invalid shell script: " + script);
        }
        require(content(control, "templates").contains("aprs-welcome-center/enable"), "Missing debconf templates");
        for (Entry entry : control.values()) require(!new String(entry.bytes(), StandardCharsets.UTF_8).contains("\r"), "CRLF in control files");
        require(!metadata.contains("[["), "Unresolved metadata placeholder");
        String jar = "usr/share/aprs-welcome-center/aprs-welcome-center.jar";
        require(data.containsKey(jar), "Missing application JAR");
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(data.get(jar).bytes()),
                MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(args[2])))), "Packaged JAR differs from build");
        require(data.get(jar).mode() == 0644, "Incorrect JAR mode");
        String launcher = "usr/bin/aprs-welcome-center";
        require(data.get(launcher).mode() == 0755 && content(data, launcher).contains("-Djava.io.tmpdir=$APRSWC_TEMP_DIR"), "Invalid launcher");
        require(data.get("usr/lib/systemd/system/aprs-welcome-center.service").mode() == 0644, "Invalid service mode");
        require(content(data, "usr/lib/systemd/system/aprs-welcome-center.service").contains("User=aprswc"), "Service user missing");
        require(data.containsKey("usr/share/doc/aprs-welcome-center/copyright"), "Missing license");
        require(data.keySet().stream().noneMatch(n -> n.startsWith("var/") || n.startsWith("etc/")), "Mutable data/config must not be shipped");
        for (var entry : data.entrySet()) if (!entry.getKey().endsWith(".jar"))
            require(!new String(entry.getValue().bytes(), StandardCharsets.UTF_8).contains("\r"), "CRLF in payload text");
        boolean boot = false, serial = false;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(data.get(jar).bytes()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().startsWith("BOOT-INF/classes/")) boot = true;
                if (entry.getName().startsWith("BOOT-INF/lib/jSerialComm-")) serial = true;
            }
        }
        require(boot && serial, "Package needs the executable Boot JAR with jSerialComm");
        System.out.println("Verified Debian metadata, ownership, modes, LF scripts, application JAR and native-library dependency: " + args[0]);
    }

    private static Map<String, Entry> tar(byte[] compressed) throws Exception {
        byte[] bytes;
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) { bytes = gzip.readAllBytes(); }
        Map<String, Entry> entries = new LinkedHashMap<>();
        for (int offset = 0; offset + 512 <= bytes.length && bytes[offset] != 0;) {
            String name = text(bytes, offset, 100).replaceFirst("^\\./", "").replaceFirst("^/", "");
            int length = octal(bytes, offset + 124, 12);
            require(offset + 512L + length <= bytes.length, "Truncated tar entry");
            require(octal(bytes, offset + 108, 8) == 0 && octal(bytes, offset + 116, 8) == 0, "Non-root package ownership: " + name);
            require(!name.contains("../"), "Unsafe package path");
            if (bytes[offset + 156] == '0' || bytes[offset + 156] == 0) {
                require(entries.put(name, new Entry(Arrays.copyOfRange(bytes, offset + 512, offset + 512 + length), octal(bytes, offset + 100, 8))) == null, "Duplicate tar entry");
            }
            offset += 512 + ((length + 511) / 512) * 512;
        }
        return entries;
    }
    private static int octal(byte[] bytes, int offset, int size) { return Integer.parseInt(text(bytes, offset, size).trim(), 8); }
    private static String text(byte[] bytes, int offset, int size) {
        int end = offset;
        while (end < offset + size && bytes[end] != 0) end++;
        return new String(bytes, offset, end - offset, StandardCharsets.UTF_8);
    }
    private static String content(Map<String, Entry> entries, String key) {
        require(entries.containsKey(key), "Missing entry: " + key);
        return new String(entries.get(key).bytes(), StandardCharsets.UTF_8);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
