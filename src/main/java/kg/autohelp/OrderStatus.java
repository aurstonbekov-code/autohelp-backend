package kg.autohelp;

/** Which status may follow which. Names match the frontend. */
public enum OrderStatus {
    searching, accepted, enroute, inprogress, completed, cancelled;

    public boolean canBecome(OrderStatus next) {
        return switch (this) {
            case searching -> next == accepted || next == cancelled;
            case accepted -> next == enroute || next == cancelled;
            case enroute -> next == inprogress || next == cancelled;
            case inprogress -> next == completed;
            case completed, cancelled -> false;
        };
    }
}
