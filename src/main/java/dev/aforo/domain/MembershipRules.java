package dev.aforo.domain;

/** Membership invariants: an organization keeps at least one owner. */
public final class MembershipRules {

    private MembershipRules() {
    }

    /**
     * Whether changing a membership from {@code current} to {@code next} removes the last owner.
     *
     * @param current    current role of the membership
     * @param next       new role, or null when the membership is removed
     * @param ownerCount number of owners of the organization before the change
     * @return true when the change would leave the organization without owners
     */
    public static boolean removesLastOwner(Role current, Role next, long ownerCount) {
        return current == Role.OWNER && next != Role.OWNER && ownerCount <= 1;
    }
}
