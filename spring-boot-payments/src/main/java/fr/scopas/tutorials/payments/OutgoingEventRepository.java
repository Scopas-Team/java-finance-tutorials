package fr.scopas.tutorials.payments;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface OutgoingEventRepository extends JpaRepository<OutgoingEvent, Long> {
    List<OutgoingEvent> findTop100ByPublishedFalseOrderByIdAsc();
}
