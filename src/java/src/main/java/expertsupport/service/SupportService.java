package expertsupport.service;

import expertsupport.algo.ExpertSelector;
import expertsupport.algo.IncidentQueue;
import expertsupport.algo.MatchResult;
import expertsupport.algo.SkillMatcher;
import expertsupport.db.DataAccessException;
import expertsupport.db.Database;
import expertsupport.db.IncidentRepository;
import expertsupport.db.ReferenceRepository;
import expertsupport.db.SessionRepository;
import expertsupport.model.Engineer;
import expertsupport.model.Equipment;
import expertsupport.model.ExpertAssignment;
import expertsupport.model.Incident;
import expertsupport.model.IncidentStatus;
import expertsupport.model.PriorityLevel;
import expertsupport.model.Protocol;
import expertsupport.model.Skill;
import expertsupport.model.WebRtcSession;
import expertsupport.model.annotation.Annotation;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Бизнес-логика шести операций таблицы 6.1 поверх PostgreSQL.
 * Правила предметной области проверяют классы модели (Incident.assignTo, ExpertAssignment.openSession,
 * WebRtcSession.close ...), сервис читает и сохраняет данные и управляет транзакциями.
 */
public class SupportService {
    private final Database database;
    private final SkillMatcher matcher;
    private final ReferenceRepository references = new ReferenceRepository();
    private final IncidentRepository incidents = new IncidentRepository(references);
    private final SessionRepository sessions = new SessionRepository(references, incidents);

    public SupportService(Database database, SkillMatcher matcher) {
        this.database = database;
        this.matcher = matcher;
    }

    public SkillMatcher getMatcher() {
        return matcher;
    }

    /** Результат операции 3: назначение (если эксперт найден) и инциденты, для которых эксперта нет. */
    public record AssignResult(Optional<ExpertAssignment> assignment, List<Integer> withoutExpert) {
    }

    // ---------------------------------------------------------------- операция 1

    /** Операция 1 «Сформировать карточку инцидента»: incident + incident_skill одной транзакцией. */
    public Incident createIncident(int equipmentId, int engineerId, String priorityCode, String title,
                                   String description, String category, List<String> skillNames) {
        PriorityLevel priority = PriorityLevel.fromCode(priorityCode);
        return inTransaction(c -> {
            Equipment equipment = references.findEquipment(c, equipmentId);
            Engineer engineer = references.findEngineer(c, engineerId);
            List<Skill> skills = references.findSkillsByName(c, skillNames);
            Incident.checkRequiredSkills(skills);
            int id = IncidentRepository.nextId(c, "incident", "incident_id");
            Incident incident = engineer.reportIncident(id, equipment, title, description, category, skills,
                    priority);
            incidents.insert(c, incident);
            return incident;
        });
    }

    // ---------------------------------------------------------------- операция 2

    /** Операция 2 / Алгоритм 2: ожидающие инциденты из БД, отсортированные слиянием по весу. */
    public List<Incident> prioritizedQueue() {
        return read(c -> {
            IncidentQueue queue = new IncidentQueue();
            incidents.findWaiting(c).forEach(queue::add);
            return queue.prioritize();
        });
    }

    public List<Incident> allIncidents() {
        return read(incidents::findAll);
    }

    // ---------------------------------------------------------------- операция 3

    /**
     * Операция 3 / Алгоритм 1 для первого по приоритету инцидента, на который есть эксперт.
     * Назначение и смена статуса инцидента — одна транзакция.
     */
    public AssignResult assignNext() {
        return inTransaction(c -> {
            IncidentQueue queue = new IncidentQueue();
            incidents.findWaiting(c).forEach(queue::add);
            ExpertSelector selector = new ExpertSelector(references.loadExperts(c), matcher);
            List<Integer> withoutExpert = new ArrayList<>();
            for (Incident candidate : queue.prioritize()) {
                Optional<MatchResult> match = selector.findBestExpert(candidate.getRequiredSkills());
                if (match.isEmpty()) {
                    withoutExpert.add(candidate.getId());
                    continue;
                }
                return new AssignResult(Optional.of(assign(c, candidate, match.get())), withoutExpert);
            }
            return new AssignResult(Optional.empty(), withoutExpert);
        });
    }

    /** Операция 3 для конкретного инцидента. */
    public AssignResult assignIncident(int incidentId) {
        return inTransaction(c -> {
            Incident incident = incidents.findById(c, incidentId);
            ExpertSelector selector = new ExpertSelector(references.loadExperts(c), matcher);
            Optional<MatchResult> match = selector.findBestExpert(incident.getRequiredSkills());
            if (match.isEmpty()) {
                return new AssignResult(Optional.empty(), List.of(incidentId));
            }
            return new AssignResult(Optional.of(assign(c, incident, match.get())), List.of());
        });
    }

    private ExpertAssignment assign(Connection c, Incident incident, MatchResult match) {
        // строка инцидента блокируется: параллельный запуск не назначит второго эксперта
        IncidentStatus current = incidents.lockStatus(c, incident.getId());
        if (current != incident.getStatus()) {
            throw new IllegalStateException("Статус инцидента " + incident.getId() + " изменился: " + current);
        }
        incident.checkCanAssign();
        int id = IncidentRepository.nextId(c, "expert_assignment", "assignment_id");
        ExpertAssignment assignment = incident.assignTo(id, match.getExpert(), match.getScore());
        sessions.insertAssignment(c, assignment);
        incidents.updateStatus(c, incident.getId(), incident.getStatus());
        return assignment;
    }

    // ---------------------------------------------------------------- операции 4–6

    /** Операция 4 «Установить P2P WebRTC-сессию». */
    public WebRtcSession openSession(int assignmentId) {
        return inTransaction(c -> {
            ExpertAssignment assignment = sessions.findAssignment(c, assignmentId);
            assignment.checkCanOpenSession();
            int id = IncidentRepository.nextId(c, "webrtc_session", "session_id");
            WebRtcSession session = assignment.openSession(id);
            sessions.insertSession(c, session);
            return session;
        });
    }

    /** Операция 5 «Нанести AR-метку на видеокадр». */
    public Annotation annotate(int sessionId, String toolType, double x1, double y1, double x2, double y2,
                               String color) {
        return inTransaction(c -> {
            WebRtcSession session = sessions.findSession(c, sessionId);
            session.checkCanAnnotate(toolType, x1, y1, x2, y2, color);
            int id = IncidentRepository.nextId(c, "annotation", "annotation_id");
            Annotation annotation = session.addAnnotation(id, toolType, x1, y1, x2, y2, color);
            sessions.insertAnnotation(c, sessionId, annotation);
            return annotation;
        });
    }

    /** Операция 6 «Оформить протокол заключения»: протокол + статус resolved одной транзакцией. */
    public Protocol close(int sessionId, String expertNotes) {
        return inTransaction(c -> {
            WebRtcSession session = sessions.findSession(c, sessionId);
            Incident incident = session.getAssignment().getIncident();
            incidents.lockStatus(c, incident.getId());
            session.checkCanClose(expertNotes);
            int id = IncidentRepository.nextId(c, "protocol", "protocol_id");
            Protocol protocol = session.close(id, expertNotes);
            sessions.insertProtocol(c, protocol);
            incidents.updateStatus(c, incident.getId(), incident.getStatus());
            return protocol;
        });
    }

    public List<SessionRepository.ChainRow> chain() {
        return read(sessions::chain);
    }

    // ---------------------------------------------------------------- транзакции

    private <T> T read(Function<Connection, T> work) {
        try (Connection c = database.connect()) {
            c.setReadOnly(true);
            return work.apply(c);
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка работы с БД: " + e.getMessage(), e);
        }
    }

    /** Всё или ничего: при любом исключении изменения откатываются. */
    private <T> T inTransaction(Function<Connection, T> work) {
        try (Connection c = database.connect()) {
            c.setAutoCommit(false);
            try {
                T result = work.apply(c);
                c.commit();
                return result;
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка работы с БД: " + e.getMessage(), e);
        }
    }
}
