package expertsupport.model;

import expertsupport.model.annotation.Annotation;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Сущность SESSION — WebRTC-сеанс по назначению.
 * AR-метки принадлежат сеансу (композиция), протокол создаётся при закрытии.
 */
public class WebRtcSession {
    private final int id;
    private final ExpertAssignment assignment;
    private final String roomId;
    private final String quality;
    private final LocalDateTime establishedAt;
    private final List<Annotation> annotations = new ArrayList<>();
    private Protocol protocol;

    WebRtcSession(int id, ExpertAssignment assignment) {
        this(id, assignment, "room_webrtc_" + assignment.getIncident().getId() + "_" + id, "HD_1080P_60FPS",
                LocalDateTime.now());
    }

    private WebRtcSession(int id, ExpertAssignment assignment, String roomId, String quality,
                          LocalDateTime establishedAt) {
        this.id = id;
        this.assignment = assignment;
        this.roomId = roomId;
        this.quality = quality;
        this.establishedAt = establishedAt;
    }

    /** Восстановление сеанса из БД; сеанс сразу привязывается к своему назначению. */
    public static WebRtcSession restore(int id, ExpertAssignment assignment, String roomId, String quality,
                                        LocalDateTime establishedAt) {
        WebRtcSession session = new WebRtcSession(id, assignment, roomId, quality, establishedAt);
        assignment.attachSession(session);
        return session;
    }

    void attachProtocol(Protocol restored) {
        this.protocol = restored;
    }

    /**
     * Операция 5 «Нанести AR-метку на видеокадр».
     * В процедурной версии — функция process_ar_annotation().
     */
    public Annotation addAnnotation(int annotationId, String toolType, double x1, double y1, double x2, double y2,
                                    String color) {
        checkCanAnnotate(toolType, x1, y1, x2, y2, color);
        Annotation annotation = Annotation.create(annotationId, toolType, x1, y1, x2, y2, color);
        annotations.add(annotation);
        return annotation;
    }

    /**
     * Операция 6 «Оформить протокол заключения».
     * В процедурной версии — функция generate_consultation_protocol().
     */
    public Protocol close(int protocolId, String expertNotes) {
        checkCanClose(expertNotes);
        protocol = new Protocol(protocolId, this, expertNotes);
        assignment.getIncident().markResolved();
        return protocol;
    }

    /** Правила операции 5: сеанс не закрыт, параметры метки допустимы. */
    public void checkCanAnnotate(String toolType, double x1, double y1, double x2, double y2, String color) {
        if (protocol != null) {
            throw new IllegalStateException("Сеанс " + id + " уже закрыт");
        }
        Annotation.validate(toolType, x1, y1, x2, y2, color);
    }

    /** Правила операции 6: протокол ещё не оформлен, заключение не пустое. */
    public void checkCanClose(String expertNotes) {
        if (protocol != null) {
            throw new IllegalStateException("Протокол по сеансу " + id + " уже оформлен");
        }
        if (expertNotes == null || expertNotes.isBlank()) {
            throw new IllegalArgumentException("Заключение эксперта не может быть пустым");
        }
    }

    public int getId() {
        return id;
    }

    public ExpertAssignment getAssignment() {
        return assignment;
    }

    public String getRoomId() {
        return roomId;
    }

    public String getQuality() {
        return quality;
    }

    public LocalDateTime getEstablishedAt() {
        return establishedAt;
    }

    public List<Annotation> getAnnotations() {
        return Collections.unmodifiableList(annotations);
    }

    public Protocol getProtocol() {
        return protocol;
    }
}
