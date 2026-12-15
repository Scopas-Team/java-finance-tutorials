package fr.scopas.tutorials.fix;

import java.util.ArrayList;
import java.util.List;

/** An order followed through a log: linked by ClOrdID, OrigClOrdID and OrderID. */
public final class Order {

    final String id;
    final List<Integer> events = new ArrayList<>();
    String symbol;
    final String side;
    final String qty;
    final String price;
    Double sent;
    Double ack;
    String status;
    String cum;
    String avg;
    double fillQty;
    double fillAmt;
    String cxlReject;
    Integer rejectedBy;
    String sentCl;
    /** OrdStatus that ended the order (2, 4, 8 or C), until a trade cancel or correction reopens it. */
    String finalState;
    Integer finalN;
    /** Last numeric CumQty (14), as written. */
    String lastCum;
    final List<Step> steps = new ArrayList<>();

    /** One message of the order's life: kind is the MsgType, or 8-ExecType for an execution report. */
    public record Step(int n, String kind, String st, String cum, String last, String px, Double time) {
    }

    Order(String id, String symbol, String side, String qty, String price) {
        this.id = id;
        this.symbol = symbol;
        this.side = side;
        this.qty = qty;
        this.price = price;
    }

    /** The first ClOrdID (or OrderID) seen. */
    public String id() {
        return id;
    }

    /** The n of every message about this order, in log order. */
    public List<Integer> events() {
        return events;
    }

    public String symbol() {
        return symbol;
    }

    public String side() {
        return side;
    }

    public String qty() {
        return qty;
    }

    public String price() {
        return price;
    }

    /** Milliseconds between the NewOrderSingle and the first ExecutionReport (SendingTime), or null. */
    public Double ack() {
        return ack;
    }

    /** Last OrdStatus (39) seen, or null. */
    public String status() {
        return status;
    }

    /** Last CumQty (14) seen, or null. */
    public String cum() {
        return cum;
    }

    /** Last AvgPx (6) seen, or null. */
    public String avg() {
        return avg;
    }

    /** CxlRejReason (102) of an OrderCancelReject, or null. */
    public String cxlReject() {
        return cxlReject;
    }

    /** Every message about this order, with the state it reports. */
    public List<Step> steps() {
        return steps;
    }

    /** OrdStatus that ended the order, or null while it is live. */
    public String finalState() {
        return finalState;
    }

    /** The n of a session or business reject of one of its messages, or null. */
    public Integer rejectedBy() {
        return rejectedBy;
    }
}
