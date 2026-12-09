package dev.storeops.core.sync

import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.UploadState

/** Tiny key=value codec so the core needs no JSON library. Escapes %, &, = and newline. */
object PayloadCodec {
    fun encode(fields: Map<String, String>): String = fields.entries.joinToString("&") { escape(it.key) + "=" + escape(it.value) }

    fun decode(text: String): Map<String, String> {
        if (text.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in text.split("&")) {
            val i = pair.indexOf('=')
            if (i < 0) continue
            out[unescape(pair.substring(0, i))] = unescape(pair.substring(i + 1))
        }
        return out
    }

    private fun escape(s: String): String =
        buildString {
            for (c in s) {
                when (c) {
                    '%' -> append("%25")
                    '&' -> append("%26")
                    '=' -> append("%3D")
                    '\n' -> append("%0A")
                    else -> append(c)
                }
            }
        }

    private fun unescape(s: String): String =
        buildString {
            var i = 0
            while (i < s.length) {
                if (s[i] == '%' && i + 2 < s.length) {
                    append(s.substring(i + 1, i + 3).toInt(16).toChar())
                    i += 3
                } else {
                    append(s[i])
                    i++
                }
            }
        }
}

/** Builds and reads the string payload of an [Op]. Also used for the evidence rows on the phone. */
object OpPayloads {
    fun transition(to: TaskStatus): String = PayloadCodec.encode(mapOf("to" to to.name))

    fun decodeTransition(payload: String): TaskStatus? = PayloadCodec.decode(payload)["to"]?.let { s -> TaskStatus.entries.firstOrNull { it.name == s } }

    fun kindFor(evidence: Evidence): OpKind =
        when (evidence) {
            is Evidence.Photo -> OpKind.ADD_PHOTO
            is Evidence.BarcodeScan -> OpKind.ADD_BARCODE_SCAN
            is Evidence.ShelfCount -> OpKind.ADD_SHELF_COUNT
            is Evidence.Note -> OpKind.ADD_NOTE
        }

    /** The task id is not in the payload: it is the op's entityId. Photo upload state is local, so it is left out. */
    fun encodeEvidence(item: EvidenceItem): String {
        val f = linkedMapOf("evidenceId" to item.evidenceId, "deviceId" to item.deviceId, "createdAt" to item.createdAt.toString())
        when (val e = item.evidence) {
            is Evidence.Photo -> {
                f["localId"] = e.localId
                f["sha256"] = e.sha256
                f["sizeBytes"] = e.sizeBytes.toString()
            }
            is Evidence.BarcodeScan -> {
                f["code"] = e.code
                f["symbology"] = e.symbology
            }
            is Evidence.ShelfCount -> {
                f["sku"] = e.sku
                f["qty"] = e.observedQty.toString()
                f["observedAt"] = e.observedAt.toString()
            }
            is Evidence.Note -> f["text"] = e.text
        }
        return PayloadCodec.encode(f)
    }

    /** Null when the payload is malformed or the kind is not an evidence kind. */
    fun decodeEvidence(
        taskId: String,
        kind: OpKind,
        payload: String,
        uploadState: UploadState = UploadState.PENDING,
    ): EvidenceItem? {
        val f = PayloadCodec.decode(payload)
        val id = f["evidenceId"] ?: return null
        val device = f["deviceId"] ?: return null
        val at = f["createdAt"]?.toLongOrNull() ?: return null
        val evidence: Evidence =
            when (kind) {
                OpKind.ADD_PHOTO ->
                    Evidence.Photo(
                        f["localId"] ?: return null,
                        f["sha256"] ?: return null,
                        f["sizeBytes"]?.toLongOrNull() ?: return null,
                        uploadState,
                    )
                OpKind.ADD_BARCODE_SCAN -> Evidence.BarcodeScan(f["code"] ?: return null, f["symbology"] ?: return null)
                OpKind.ADD_SHELF_COUNT ->
                    Evidence.ShelfCount(
                        f["sku"] ?: return null,
                        f["qty"]?.toIntOrNull() ?: return null,
                        f["observedAt"]?.toLongOrNull() ?: return null,
                    )
                OpKind.ADD_NOTE -> Evidence.Note(f["text"] ?: return null)
                OpKind.TRANSITION -> return null
            }
        return EvidenceItem(id, taskId, device, at, evidence)
    }

    fun decodeEvidence(op: Op): EvidenceItem? = decodeEvidence(op.entityId, op.kind, op.payload)
}
