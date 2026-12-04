package expertsupport.model;

import java.time.LocalDateTime;

/** Сущность PROTOCOL — протокол экспертного заключения по сеансу. */
public class Protocol {
    private final int id;
    private final WebRtcSession session;
    private final String expertNotes;
    private final LocalDateTime closedAt;

    Protocol(int id, WebRtcSession session, String expertNotes) {
        this(id, session, expertNotes, LocalDateTime.now());
    }

    private Protocol(int id, WebRtcSession session, String expertNotes, LocalDateTime closedAt) {
        this.id = id;
        this.session = session;
        this.expertNotes = expertNotes;
        this.closedAt = closedAt;
    }

    /** Восстановление протокола из БД; протокол сразу привязывается к сеансу. */
    public static Protocol restore(int id, WebRtcSession session, String expertNotes, LocalDateTime closedAt) {
        Protocol protocol = new Protocol(id, session, expertNotes, closedAt);
        session.attachProtocol(protocol);
        return protocol;
    }

    public int getId() {
        return id;
    }

    public WebRtcSession getSession() {
        return session;
    }

    public String getExpertNotes() {
        return expertNotes;
    }

    public LocalDateTime getClosedAt() {
        return closedAt;
    }
}
