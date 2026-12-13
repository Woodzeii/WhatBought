package com.example.smartbudget.domain.usecase

import com.example.smartbudget.domain.model.ParsedNotificationEvent
import com.example.smartbudget.domain.model.Transaction
import com.example.smartbudget.domain.model.TransactionStatus
import com.example.smartbudget.domain.repository.TransactionRepository
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs

class ProcessIncomingNotificationUseCase @Inject constructor(
    private val transactionRepository: TransactionRepository
) {
    suspend operator fun invoke(event: ParsedNotificationEvent): Transaction =
        transactionRepository.withTransaction {
            val candidates = transactionRepository.findCandidateForEnrichment(
                amount = event.amount,
                minTimestamp = event.timestamp - ENRICHMENT_WINDOW_MILLIS,
                maxTimestamp = event.timestamp + ENRICHMENT_WINDOW_MILLIS
            )
            val candidate = candidates.asSequence().filter { transaction ->
                val existingSources = transaction.sources
                    .split(SOURCE_SEPARATOR)
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                event.source !in existingSources &&
                    (transaction.cardLast4 == null ||
                        event.cardLast4 == null ||
                        transaction.cardLast4 == event.cardLast4)
            }.minByOrNull { transaction -> abs(transaction.timestamp - event.timestamp) }

            if (candidate == null) {
                val uuid = UUID.randomUUID().toString()
                val transaction = Transaction(
                    uuid = uuid,
                    amount = event.amount,
                    timestamp = event.timestamp,
                    merchant = event.merchant,
                    bankName = event.bankName,
                    cardLast4 = event.cardLast4,
                    category = null,
                    comment = null,
                    sources = event.source,
                    status = TransactionStatus.NEW_UNPROCESSED,
                    notificationId = uuid.hashCode(),
                    createdAt = System.currentTimeMillis()
                )
                transactionRepository.insert(transaction)
                transaction
            } else {
                val enriched = candidate.copy(
                    merchant = candidate.merchant ?: event.merchant,
                    bankName = candidate.bankName ?: event.bankName,
                    cardLast4 = candidate.cardLast4 ?: event.cardLast4,
                    sources = if (candidate.sources.isBlank()) {
                        event.source
                    } else {
                        "${candidate.sources}$SOURCE_SEPARATOR${event.source}"
                    }
                )
                transactionRepository.update(enriched)
                enriched
            }
        }

    private companion object {
        const val ENRICHMENT_WINDOW_MILLIS = 180_000L
        const val SOURCE_SEPARATOR = ","
    }
}
