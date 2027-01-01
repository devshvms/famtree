package in.shvms.famt_be.dto.requests;

public record ChangePasswordRequest(String currentPassword, String newPassword) {}
