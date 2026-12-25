package com.capstone.findmyitem.verification.dto;

public record VerificationResultInfo(
        String analysisStatus,
        String result,
        String reasoning,
        String modelName
) {
}
