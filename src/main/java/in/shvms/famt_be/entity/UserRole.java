package in.shvms.famt_be.entity;

/**
 * A family has an administrator and it has members. That is the whole model.
 *
 * <p>There is no viewer tier: the previous GUEST_VIEWER constant was never
 * referenced anywhere and is gone. ADMIN may invite and remove members and
 * curate the shared location hierarchy; MEMBER may read and edit the family's
 * own genealogical records. Anything finer than that belongs in a future
 * permission model, not in a role name.
 */
public enum UserRole {
    ADMIN,
    MEMBER
}
