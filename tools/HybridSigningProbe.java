/* Adapted from the PComics release verifier.
MIT License

Copyright (c) 2026 ComicViewer contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/
import com.android.apksig.ApkVerifier;
import com.android.apksig.SigningCertificateLineage;

import java.io.File;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Release and fixture verifier using Build Tools 37.0.0, never bundled in the app. */
public final class HybridSigningProbe {
    private static void require(boolean valid, String reason) {
        if (!valid) throw new IllegalStateException(reason);
    }

    private static String pin(X509Certificate certificate) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
    }

    private static SigningCertificateLineage.SignerCapabilities checkBranch(
            ApkVerifier.Result.V3SchemeSignerInfo signer, String parent, String leaf, boolean classical) throws Exception {
        require(pin(signer.getCertificate()).equals(leaf), "Wrong hybrid signer");
        return checkHistory(signer.getSigningCertificateLineage(), parent, leaf, classical);
    }

    private static SigningCertificateLineage.SignerCapabilities checkHistory(
            SigningCertificateLineage history, String parent, String leaf, boolean classical) throws Exception {
        require(history != null, "Missing proof of rotation");
        List<X509Certificate> chain = history.getCertificatesInLineage();
        require(chain.size() == 2 && pin(chain.get(0)).equals(parent) && pin(chain.get(1)).equals(leaf),
                "Unexpected signing ancestry");
        for (var certificate : chain) {
            require(!certificate.getSubjectX500Principal().getName().contains("CN=Android Debug"),
                    "Debug signing identity");
        }
        var key = chain.get(1).getPublicKey();
        require(!java.util.Arrays.equals(chain.get(0).getPublicKey().getEncoded(), key.getEncoded()),
                "Hybrid signer reuses original public key");
        require(classical == (key instanceof java.security.interfaces.RSAPublicKey), "Wrong signer role");
        if (key instanceof java.security.interfaces.RSAPublicKey rsa) {
            require(rsa.getModulus().bitLength() == 4096, "Expected RSA-4096");
        } else {
            java.security.KeyFactory.getInstance("ML-DSA-65").generatePublic(
                    new java.security.spec.X509EncodedKeySpec(key.getEncoded()));
        }
        return history.getSignerCapabilities(chain.get(0));
    }

    private static void checkCapabilities(SigningCertificateLineage.SignerCapabilities first,
            SigningCertificateLineage.SignerCapabilities second, boolean rollback) {
        require(first.equals(second) && first.hasInstalledData() && first.hasRollback() == rollback,
                "Unexpected rotation capabilities");
    }

    private static void verify(File apk, String base, String classical, String pqc, boolean rollback)
            throws Exception {
        // Check the whole supported range plus individual platform decisions. A valid
        // legacy signature alone must never pass the hybrid check.
        // Include pre-v3 platforms explicitly to audit v2 despite the API 29 install floor.
        ApkVerifier.Result full = new ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(24).build().verify();
        require(full.isVerified(), "Invalid APK " + full.getAllErrors());
        require(full.isVerifiedUsingV2Scheme() && full.isVerifiedUsingV3Scheme() &&
                !full.isVerifiedUsingV31Scheme() && full.isVerifiedUsingV32Scheme(), "Missing or unexpected scheme");
        require(full.getV2SchemeSigners().size() == 1 && full.getV3SchemeSigners().size() == 1 &&
                pin(full.getV2SchemeSigners().get(0).getCertificate()).equals(base) &&
                pin(full.getV3SchemeSigners().get(0).getCertificate()).equals(base), "Wrong legacy signer");
        var hybrid = full.getV32SchemeSigner();
        var c = hybrid.getClassicalSignerInfo();
        var p = hybrid.getPqcSignerInfo();
        // Build Tools 37 may encode the API 37 boundary as API 36 + dev release.
        // Check the effective platform decisions below as well as equality of the two branches.
        require(c.getMinSdkVersion() == p.getMinSdkVersion() && c.getMaxSdkVersion() == p.getMaxSdkVersion() &&
                c.getSignerTargetsDevRelease() == p.getSignerTargetsDevRelease(), "Inconsistent hybrid SDK ranges");
        var first = checkBranch(c, base, classical, true);
        var second = checkBranch(p, base, pqc, false);
        checkCapabilities(first, second, rollback);
        for (int api : new int[]{26, 29, 36, 37}) {
            var result = new ApkVerifier.Builder(apk)
                    .setMinCheckedPlatformVersion(api).setMaxCheckedPlatformVersion(api).build().verify();
            require(result.isVerified() && result.isVerifiedUsingV2Scheme() == (api == 26) &&
                    result.isVerifiedUsingV3Scheme() == (api >= 29) &&
                    result.isVerifiedUsingV32Scheme() == (api == 37), "Unexpected verification on API " + api);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 5 || !Set.of("true", "false").contains(args[4])) {
            throw new IllegalArgumentException("Expected APK, three distinct certificate pins and rollback flag");
        }
        Set.of(args[1], args[2], args[3]); // Reject duplicate certificate pins.
        File source = new File(args[0]);
        boolean rollback = Boolean.parseBoolean(args[4]);
        if (source.isDirectory()) {
            var classical = SigningCertificateLineage.readFromFile(new File(source, "classical.lineage"));
            var pqc = SigningCertificateLineage.readFromFile(new File(source, "pqc.lineage"));
            checkCapabilities(checkHistory(classical, args[1], args[2], true),
                    checkHistory(pqc, args[1], args[3], false), rollback);
        } else {
            verify(source, args[1], args[2], args[3], rollback);
        }
    }
}
