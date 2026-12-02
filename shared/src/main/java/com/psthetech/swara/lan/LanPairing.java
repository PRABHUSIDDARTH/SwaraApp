package com.psthetech.swara.lan;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.util.Arrays;
import org.bouncycastle.crypto.CryptoException;
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant;
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload;
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload;
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload;

/** J-PAKE authenticates a short code and binds the exchange to this TLS server certificate. */
final class LanPairing {
    private LanPairing() {}

    static void authenticate(DataInputStream in, DataOutputStream out, String code,
                             byte[] fingerprint, boolean server) throws IOException {
        String channel = Arrays.toString(fingerprint);
        String source = "swara-source:" + channel;
        String viewer = "swara-viewer:" + channel;
        String partner = server ? viewer : source;
        JPAKEParticipant participant = new JPAKEParticipant(server ? source : viewer, code.toCharArray());
        try {
            JPAKERound1Payload first = participant.createRound1PayloadToSend();
            write(out, first.getGx1(), first.getGx2());
            write(out, first.getKnowledgeProofForX1());
            write(out, first.getKnowledgeProofForX2());
            out.flush();
            participant.validateRound1PayloadReceived(new JPAKERound1Payload(
                    partner, read(in), read(in), readProof(in), readProof(in)));

            JPAKERound2Payload second = participant.createRound2PayloadToSend();
            write(out, second.getA());
            write(out, second.getKnowledgeProofForX2s());
            out.flush();
            participant.validateRound2PayloadReceived(new JPAKERound2Payload(partner, read(in), readProof(in)));

            BigInteger key = participant.calculateKeyingMaterial();
            write(out, participant.createRound3PayloadToSend(key).getMacTag());
            out.flush();
            participant.validateRound3PayloadReceived(new JPAKERound3Payload(partner, read(in)), key);
        } catch (CryptoException | IllegalArgumentException e) {
            throw new IOException("Pairing verification failed.", e);
        }
    }

    private static BigInteger[] readProof(DataInputStream in) throws IOException {
        return new BigInteger[]{read(in), read(in)};
    }

    private static BigInteger read(DataInputStream in) throws IOException {
        int size = in.readUnsignedShort();
        // NIST 3072-bit group elements plus the optional positive sign byte.
        if (size < 1 || size > 385) throw new IOException("Invalid pairing message.");
        byte[] bytes = new byte[size];
        in.readFully(bytes);
        return new BigInteger(bytes);
    }

    private static void write(DataOutputStream out, BigInteger... values) throws IOException {
        for (BigInteger value : values) {
            byte[] bytes = value.toByteArray();
            out.writeShort(bytes.length);
            out.write(bytes);
        }
    }
}
