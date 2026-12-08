package nl.iziairco;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

public final class UpdateIntegritySmoke {
    private static void require(boolean value) {
        if (!value) throw new AssertionError("Update integrity assertion");
    }
    private static void reject(File file, String digest) throws Exception {
        try { UpdateIntegrity.verifyFile(file,digest); }
        catch (IOException expected) { return; }
        throw new AssertionError("Invalid update accepted");
    }
    public static void main(String[] args) throws Exception {
        String digest="sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        require(UpdateIntegrity.validDigest(digest));
        require(!UpdateIntegrity.validDigest(null));
        require(!UpdateIntegrity.validDigest(""));
        require(!UpdateIntegrity.validDigest("sha256:abc"));
        require(UpdateIntegrity.matches(digest,digest));
        require(!UpdateIntegrity.matches(digest,digest.replace('b','c')));
        File f=File.createTempFile("izi-integrity",".apk");
        try {
            Files.write(f.toPath(),"abc".getBytes(StandardCharsets.US_ASCII));
            UpdateIntegrity.verifyFile(f,digest);
            reject(f,"");
            reject(f,null);
            reject(f,"sha256:abc");
            Files.write(f.toPath(),"abd".getBytes(StandardCharsets.US_ASCII));
            reject(f,digest);
        } finally { f.delete(); }
        System.out.println("Update integrity smoke passed");
    }
}
