package fr.scopas.tutorials.payments;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ProcessedRequestRepository extends JpaRepository<ProcessedRequest, UUID> {
}
