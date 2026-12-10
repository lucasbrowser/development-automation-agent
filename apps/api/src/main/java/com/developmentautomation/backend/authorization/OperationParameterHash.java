package com.developmentautomation.backend.authorization;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class OperationParameterHash {
    private OperationParameterHash() {
    }

    public static String calculate(OperationContract contract) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var output = new DataOutputStream(bytes)) {
                output.writeUTF(contract.operationId());
                output.writeUTF(contract.version());
                output.writeUTF(contract.workspaceId());
                output.writeUTF(contract.workspaceRoot().toString());
                output.writeUTF(contract.destinationRelativePath());
                output.writeUTF(contract.content());
                output.writeUTF(contract.writePolicy().name());
                output.writeUTF(contract.correlationId());
            }
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Could not calculate operation hash", ex);
        }
    }
}
