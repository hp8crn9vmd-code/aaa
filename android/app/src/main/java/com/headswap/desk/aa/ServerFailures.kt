package com.headswap.desk.aa

class ServerFailures(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    @Volatile private var refusedSince = NONE

    /** Когда закончилась последняя установленная сессия (наш ByeBye или обрыв); NONE - в этом цикле такой не было. */
    @Volatile private var lastEndAt = NONE

    /** Подряд принятых по TCP подключений без VERSION_RESPONSE. */
    @Volatile var versionHangs = 0
        private set

    /** Хоть раз за процесс установилась настоящая AA-сессия: сервер работал. Не сбрасывается. */
    @Volatile var worked = false
        private set

    /** Сколько миллисекунд сервер отказывает без перерыва (0 = не отказывает). */
    val refusedForMs: Long get() = refusedSince.let { if (it == NONE) 0L else now() - it }

    fun onRefused() {
        if (refusedSince == NONE) refusedSince = now()
        versionHangs = 0
    }

    /** TCP принят: порт уже не отказывает (дальше решит VERSION_RESPONSE). */
    fun onTcpAccepted() {
        refusedSince = NONE
    }

    fun onNoVersionResponse() {
        refusedSince = NONE
        versionHangs++
    }

    /** Сессия установилась: сервер работает, серии обнуляются. */
    fun onEstablished() {
        reset()
        worked = true
    }

    /** Установленная сессия закончилась (наш ByeBye или обрыв): ближайшие [RELISTEN_MS] отказ - норма, AA снова поднимает порт. */
    fun onSessionEnded() {
        lastEndAt = now()
    }

    /** Наша установленная сессия закончилась меньше [RELISTEN_MS] назад: AA ещё может не слушать порт. */
    fun inRelistenWindow(): Boolean = lastEndAt.let { it != NONE && now() - it < RELISTEN_MS }

    /**
     * Сервер отказывает, и это не окно [RELISTEN_MS] после закрытия нашей же сессии: на свежем старте моста отказ
     * значит, что сервер не запущен. Запас на перезапуск порта нужен только сразу после своего ByeBye.
     */
    val refusedFresh: Boolean
        get() = refusedSince != NONE && (lastEndAt == NONE || refusedSince - lastEndAt >= RELISTEN_MS)

    /**
     * Пора просить пользователя включить сервер (текст заглушки на ГУ): зависания подряд, отказ у сервера, который
     * в этом процессе ещё не работал, отказ вне окна после закрытия своей сессии ([refusedFresh]) или отказ дольше
     * [START_HINT_REFUSED_MS] у работавшего (как HomeLogic.REFUSED_DOWN_MS).
     */
    fun needsStart(): Boolean =
        versionHangs >= START_HINT_HANGS ||
            (refusedSince != NONE && (!worked || refusedFresh || refusedForMs >= START_HINT_REFUSED_MS))

    /** Любой другой исход (голый EOF, TLS и т.п.), начало и конец цикла коннектора. */
    fun reset() {
        refusedSince = NONE
        versionHangs = 0
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val START_HINT_REFUSED_MS = 15_000L
        const val RELISTEN_MS = 10_000L
        const val START_HINT_HANGS = 2
    }
}
