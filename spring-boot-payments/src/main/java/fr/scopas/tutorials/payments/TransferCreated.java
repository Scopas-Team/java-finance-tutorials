package fr.scopas.tutorials.payments;

/** The response: the transfer id and its status. */
public record TransferCreated(Long transferId, String status) {
}
