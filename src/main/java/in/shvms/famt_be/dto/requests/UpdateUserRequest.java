package in.shvms.famt_be.dto.requests;

import in.shvms.famt_be.entity.UserRole;

import java.util.Set;

/** Fields left null keep their current value. */
public record UpdateUserRequest(Set<UserRole> roles, Boolean isActive) {}
