package br.com.assistentezap.core

// Contratos entre módulos (ARCHITECTURE.md §6). Somente tipos; sem lógica.
// Alterar aqui exige atualizar ARCHITECTURE.md §6 e PROJECT_CONTEXT.md.

enum class RecognitionMode { COMMAND, DICTATION }

data class Utterance(
    val text: String,
    val mode: RecognitionMode,
    val confidence: Float?,
    val durationMs: Long,
    val startedAt: Long,
)

enum class IntentType {
    CHECK_NEW, READ_MESSAGES, READ_FROM_CONTACT, SELECT_ITEM, REPLY_TEXT,
    PLAY_AUDIO, STOP_AUDIO, SEND_AUDIO, FINISH_AUDIO, CALL_INFO,
    ASSIGN_ALIAS, SET_PREFERENCE, OPEN_CHAT, LIST_CONTACTS,
    CONFIRM, DENY, CANCEL, REPEAT, BACK, STOP, HELP,
    UNKNOWN,
}

/** TODAY = "de hoje" (PHASE_07 item 8: lê o histórico da conversa desde o separador "Hoje"). */
enum class MessageScope { RECENT, ALL_UNREAD, LAST, TODAY }

/**
 * [learned] = o score veio de uma variante fonética aprendida do usuário (memória individual), não do nome cadastrado.
 * Candidato aprendido nunca autoriza ação direta: o diálogo sempre confirma ("Você quis dizer X?").
 */
data class ContactCandidate(val contactId: Long, val score: Float, val learned: Boolean = false) {
    companion object {
        /** Conversa consigo mesmo ("Você" no WhatsApp). */
        const val SELF_ID = -100L
    }
}

data class ContactRef(val raw: String, val candidates: List<ContactCandidate> = emptyList())

data class PreferenceChange(val key: String, val value: String)

data class Entities(
    val contact: ContactRef? = null,
    /** 1..n a partir do início; 0 = próximo(a); negativos contam do fim: -1 = último, -2 = penúltimo, -3 = antepenúltimo. */
    val ordinal: Int? = null,
    val messageBody: String? = null,
    val scope: MessageScope? = null,
    val aliasTarget: ContactRef? = null,
    val preference: PreferenceChange? = null,
)

enum class InterpretationSource { UNIVERSAL, RULES, CONTEXT }

data class Interpretation(
    val intent: IntentType,
    val entities: Entities = Entities(),
    /** 0..1. */
    val confidence: Float,
    val alternatives: List<Pair<IntentType, Float>> = emptyList(),
    val source: InterpretationSource,
)

enum class MessageKind { TEXT, VOICE, IMAGE, VIDEO, DOC, OTHER }

data class IncomingMessage(
    val id: String,
    val chatKey: String,
    val senderName: String,
    val isGroup: Boolean,
    val groupName: String?,
    val kind: MessageKind,
    val text: String?,
    val voiceDurationSec: Int?,
    val postedAt: Long,
    val notifKey: String?,
    val replyAvailable: Boolean,
)

/**
 * Item lido da conversa aberta no WhatsApp (PHASE_07 item 8), em ordem cronológica. [fromMe] null = não se sabe
 * (estrutura ainda não inspecionada). O texto nunca vai para o log.
 */
data class ChatEntry(
    val kind: MessageKind,
    val text: String?,
    val voiceDurationSec: Int?,
    val fromMe: Boolean?,
)

data class ChatHistory(val result: OperationResult, val entries: List<ChatEntry> = emptyList())

/** Operação em curso que adia o anúncio de mensagens novas (PHASE_07 item 5). Ligações nunca são adiadas. */
enum class BusyReason { AUDIO, RECORDING, CONVERSATION }

/** Mensagens que chegaram durante uma operação; entregues num resumo único quando ela termina. */
data class QueuedNotices(val reason: BusyReason, val messages: List<IncomingMessage>)

enum class CallState { RINGING, ENDED }

data class CallEvent(
    val callerName: String?,
    val isNumberOnly: Boolean,
    val app: String,
    val state: CallState,
    val postedAt: Long,
)

enum class OperationStatus { SUCCESS, UNCONFIRMED, FAILED, UNAVAILABLE }

/** E0 nenhuma · E1 ação despachada · E2 mudança de UI/estado observada · E3 confirmação independente. */
enum class Evidence { E0, E1, E2, E3 }

data class OperationResult(
    val status: OperationStatus,
    val evidence: Evidence,
    val reason: String? = null,
)
