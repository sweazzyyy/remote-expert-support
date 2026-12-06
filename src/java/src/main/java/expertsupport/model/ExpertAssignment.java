package expertsupport.model;

import java.time.LocalDateTime;

/** Сущность EXPERT_ASSIGNMENT — назначение эксперта на инцидент. */
public class ExpertAssignment {
    private final int id;
    private final Incident incident;
    private final Expert expert;
    private final double score;
    private final LocalDateTime assignedAt;
    private WebRtcSession session;

    ExpertAssignment(int id, Incident incident, Expert expert, double score) {
        this(id, incident, expert, score, LocalDateTime.now());
    }

    private ExpertAssignment(int id, Incident incident, Expert expert, double score, LocalDateTime assignedAt) {
        this.id = id;
        this.incident = incident;
        this.expert = expert;
        this.score = score;
        this.assignedAt = assignedAt;
    }

    /** Восстановление назначения, прочитанного из БД. Сеанс (если есть) подключает WebRtcSession.restore(). */
    public static ExpertAssignment restore(int id, Incident incident, Expert expert, double score,
                                           LocalDateTime assignedAt) {
        return new ExpertAssignment(id, incident, expert, score, assignedAt);
    }

    void attachSession(WebRtcSession restored) {
        this.session = restored;
    }

    /**
     * Операция 4 «Установить P2P WebRTC-сессию».
     * В процедурной версии — функция setup_webrtc_session().
     * По одному назначению открывается не более одного сеанса (кратность 0..1).
     */
    public WebRtcSession openSession(int sessionId) {
        checkCanOpenSession();
        session = new WebRtcSession(sessionId, this);
        return session;
    }

    /** Правило операции 4: по назначению открывается не более одного сеанса. */
    public void checkCanOpenSession() {
        if (session != null) {
            throw new IllegalStateException("По назначению " + id + " уже открыт сеанс " + session.getId());
        }
    }

    public int getId() {
        return id;
    }

    public Incident getIncident() {
        return incident;
    }

    public Expert getExpert() {
        return expert;
    }

    public double getScore() {
        return score;
    }

    public LocalDateTime getAssignedAt() {
        return assignedAt;
    }

    /** Сеанс по назначению или null, если он ещё не открыт. */
    public WebRtcSession getSession() {
        return session;
    }
}
