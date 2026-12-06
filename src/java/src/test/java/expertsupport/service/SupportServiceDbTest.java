package expertsupport.service;

import expertsupport.algo.HashSetSkillMatcher;
import expertsupport.algo.ListScanSkillMatcher;
import expertsupport.db.Database;
import expertsupport.db.NotFoundException;
import expertsupport.model.ExpertAssignment;
import expertsupport.model.Incident;
import expertsupport.model.Protocol;
import expertsupport.model.WebRtcSession;
import expertsupport.model.annotation.Annotation;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static expertsupport.service.DbTestSupport.count;
import static expertsupport.service.DbTestSupport.evidence;
import static expertsupport.service.DbTestSupport.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Интеграционные тесты операций 1–6 на PostgreSQL (сценарии T-01…T-26 протокола tests/test_cases.md).
 * Перед каждым сценарием БД сбрасывается к db/seed.sql. Включаются явно: mvn test -Dit.db=true.
 * Подключение — как у программы: db.properties или RES_DB_URL / RES_DB_USER / RES_DB_PASSWORD.
 */
@Tag("db")
class SupportServiceDbTest {
    private static Database db;
    private SupportService service;

    @BeforeAll
    static void connect() {
        assumeTrue(DbTestSupport.enabled(), "интеграционные тесты выключены (нужен -Dit.db=true)");
        db = Database.fromEnvironment();
    }

    @AfterAll
    static void leaveSeedState() {
        if (db != null) {
            DbTestSupport.reset(db); // после тестов БД снова в исходном состоянии seed.sql
        }
    }

    @BeforeEach
    void resetDatabase() {
        DbTestSupport.reset(db);
        service = new SupportService(db, new ListScanSkillMatcher());
    }

    private long rows(String table) {
        return count(db, "SELECT count(*) FROM " + table);
    }

    private String status(int incidentId) {
        return text(db, "SELECT status FROM incident WHERE incident_id = ?", incidentId);
    }

    private SupportService restarted() {
        // новый экземпляр сервиса с новыми подключениями — имитация перезапуска программы
        return new SupportService(Database.fromEnvironment(), new ListScanSkillMatcher());
    }

    // ================================================================ операция 1

    @Test
    @DisplayName("T-01 create: позитивный — инцидент и его навыки сохранены")
    void createPositive() {
        Incident inc = service.createIncident(502, 202, "high", "Нет сигнала с контроллера", "Контроллер не отвечает",
                "электроника", List.of("датчики", "автоматика"));
        assertEquals(1005, inc.getId());
        String row = text(db, "SELECT incident_id, priority_level, status FROM incident WHERE incident_id = 1005");
        String skills = text(db, "SELECT skill_id FROM incident_skill WHERE incident_id = 1005 ORDER BY skill_id");
        assertEquals("1005|high|created", row);
        assertEquals("4; 5", skills);
        evidence("T-01", "создан инцидент " + inc.getId() + "; incident: " + row + "; incident_skill.skill_id: " + skills);
    }

    @Test
    @DisplayName("T-02 create: негативный — неизвестный навык, БД не изменена, номер не израсходован")
    void createUnknownSkill() {
        NotFoundException e = assertThrows(NotFoundException.class, () -> service.createIncident(501, 201, "low",
                "t", "d", "компрессоры", List.of("сварка")));
        assertEquals(4, rows("incident"));
        Incident next = service.createIncident(501, 201, "low", "t", "d", "компрессоры", List.of("компрессоры"));
        assertEquals(1005, next.getId());
        evidence("T-02", "«" + e.getMessage() + "»; строк incident после отказа: 4; следующий инцидент получил номер "
                + next.getId());
    }

    @Test
    @DisplayName("T-03 create: граница — повторяющийся навык сохраняется один раз")
    void createDuplicateSkill() {
        service.createIncident(502, 202, "medium", "t", "d", "электроника", List.of("датчики", "датчики"));
        long n = count(db, "SELECT count(*) FROM incident_skill WHERE incident_id = 1005");
        assertEquals(1, n);
        evidence("T-03", "навыки [датчики, датчики] → строк incident_skill: " + n);
    }

    @Test
    @DisplayName("T-04 create: негативный — автор не инженер (101 — эксперт)")
    void createNotEngineer() {
        NotFoundException e = assertThrows(NotFoundException.class, () -> service.createIncident(501, 101, "low",
                "t", "d", "c", List.of("компрессоры")));
        assertEquals(4, rows("incident"));
        evidence("T-04", "«" + e.getMessage() + "»; строк incident: " + rows("incident"));
    }

    @Test
    @DisplayName("T-05 create: транзакция — сбой при записи навыков откатывает и сам инцидент")
    void createIsAtomic() {
        // искусственный сбой второй команды транзакции: навык 5 временно запрещён ограничением
        DbTestSupport.execute(db, "ALTER TABLE incident_skill ADD CONSTRAINT test_block CHECK (skill_id <> 5) NOT VALID");
        assertThrows(RuntimeException.class, () -> service.createIncident(502, 202, "high", "t", "d", "электроника",
                List.of("автоматика", "датчики")));
        long incidents = rows("incident");
        long links = count(db, "SELECT count(*) FROM incident_skill WHERE incident_id > 1004");
        assertEquals(4, incidents);
        assertEquals(0, links);
        evidence("T-05", "ошибка при вставке incident_skill → строк incident: " + incidents
                + ", новых incident_skill: " + links + " (откат всей транзакции)");
    }

    // ================================================================ операция 2

    @Test
    @DisplayName("T-06 queue: позитивный — порядок 1003, 1001, 1002, 1004 (совпадает с Q1)")
    void queuePositive() {
        List<Integer> ids = service.prioritizedQueue().stream().map(Incident::getId).toList();
        String q1 = text(db, "SELECT i.incident_id FROM incident i JOIN priority p USING (priority_level) "
                + "WHERE i.status = 'created' ORDER BY p.weight DESC, i.created_at, i.incident_id");
        assertEquals(List.of(1003, 1001, 1002, 1004), ids);
        assertEquals("1003; 1001; 1002; 1004", q1);
        evidence("T-06", "Алгоритм 2: " + ids + "; запрос Q1: " + q1);
    }

    @Test
    @DisplayName("T-07 queue: граница — равный вес (1001 и новый 1005, high) — порядок поступления")
    void queueEqualWeight() {
        service.createIncident(502, 202, "high", "t", "d", "электроника", List.of("датчики"));
        List<Integer> ids = service.prioritizedQueue().stream().map(Incident::getId).toList();
        assertEquals(List.of(1003, 1001, 1005, 1002, 1004), ids);
        evidence("T-07", "очередь: " + ids);
    }

    @Test
    @DisplayName("T-08 queue: граница — нет инцидентов в статусе created → пустая очередь")
    void queueEmpty() {
        DbTestSupport.execute(db, "UPDATE incident SET status = 'resolved'");
        List<Incident> q = service.prioritizedQueue();
        assertTrue(q.isEmpty());
        evidence("T-08", "все инциденты resolved → очередь из " + q.size() + " элементов");
    }

    // ================================================================ операция 3

    @Test
    @DisplayName("T-09 assign: позитивный — 1003 пропущен, 1001 → эксперт 101, score 205, статус assigned")
    void assignPositive() {
        SupportService.AssignResult r = service.assignNext();
        ExpertAssignment a = r.assignment().orElseThrow();
        String row = text(db, "SELECT assignment_id, incident_id, expert_id, score FROM expert_assignment");
        assertEquals(List.of(1003), r.withoutExpert());
        assertEquals("4001|1001|101|205.00", row);
        assertEquals("assigned", status(1001));
        evidence("T-09", "без эксперта: " + r.withoutExpert() + "; назначен " + a.getExpert().getFullName()
                + "; expert_assignment: " + row + "; incident 1001: " + status(1001));
    }

    @Test
    @DisplayName("T-10 assign: негативный — для 1003 эксперта нет, записи не созданы")
    void assignNoExpert() {
        SupportService.AssignResult r = service.assignIncident(1003);
        assertTrue(r.assignment().isEmpty());
        assertEquals(0, rows("expert_assignment"));
        assertEquals("created", status(1003));
        evidence("T-10", "назначение: нет; строк expert_assignment: 0; incident 1003: " + status(1003));
    }

    @Test
    @DisplayName("T-11 assign: негативный — повторное назначение на 1001 отклонено")
    void assignTwice() {
        service.assignIncident(1001);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.assignIncident(1001));
        assertEquals(1, rows("expert_assignment"));
        evidence("T-11", "«" + e.getMessage() + "»; строк expert_assignment: " + rows("expert_assignment"));
    }

    @Test
    @DisplayName("T-12 assign: Алгоритм 1 — ListScan и HashSet дают одинаковый результат на данных БД")
    void assignBothMatchers() {
        ExpertAssignment list = service.assignNext().assignment().orElseThrow();
        DbTestSupport.reset(db);
        ExpertAssignment hash = new SupportService(db, new HashSetSkillMatcher()).assignNext().assignment()
                .orElseThrow();
        assertEquals(list.getExpert().getId(), hash.getExpert().getId());
        assertEquals(list.getScore(), hash.getScore(), 1e-9);
        evidence("T-12", "list: эксперт " + list.getExpert().getId() + ", score " + list.getScore()
                + "; hash: эксперт " + hash.getExpert().getId() + ", score " + hash.getScore());
    }

    @Test
    @DisplayName("T-13 assign: негативный — несуществующий инцидент 9999")
    void assignMissing() {
        NotFoundException e = assertThrows(NotFoundException.class, () -> service.assignIncident(9999));
        evidence("T-13", "«" + e.getMessage() + "»; строк expert_assignment: " + rows("expert_assignment"));
    }

    // ================================================================ операция 4

    @Test
    @DisplayName("T-14 session: позитивный — сеанс 7001, комната room_webrtc_1001_7001")
    void sessionPositive() {
        service.assignNext();
        WebRtcSession s = service.openSession(4001);
        String row = text(db, "SELECT session_id, assignment_id, room_id FROM webrtc_session");
        assertEquals("7001|4001|room_webrtc_1001_7001", row);
        evidence("T-14", "webrtc_session: " + row + " (объект: " + s.getRoomId() + ")");
    }

    @Test
    @DisplayName("T-15 session: негативный — второй сеанс по назначению 4001 отклонён")
    void sessionTwice() {
        service.assignNext();
        service.openSession(4001);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.openSession(4001));
        assertEquals(1, rows("webrtc_session"));
        evidence("T-15", "«" + e.getMessage() + "»; строк webrtc_session: " + rows("webrtc_session"));
    }

    @Test
    @DisplayName("T-16 session: негативный — несуществующее назначение 9999")
    void sessionMissing() {
        NotFoundException e = assertThrows(NotFoundException.class, () -> service.openSession(9999));
        assertEquals(0, rows("webrtc_session"));
        evidence("T-16", "«" + e.getMessage() + "»; строк webrtc_session: 0");
    }

    // ================================================================ операция 5

    private int openedSession() {
        service.assignNext();
        return service.openSession(4001).getId();
    }

    @Test
    @DisplayName("T-17 annotate: позитивный — метка сохранена")
    void annotatePositive() {
        Annotation a = service.annotate(openedSession(), "arrow", 0.25, 0.40, 0.60, 0.75, "#00FF00");
        String row = text(db, "SELECT annotation_id, session_id, tool_type, x1, y1, x2, y2, color FROM annotation");
        assertEquals("9001|7001|arrow|0.2500|0.4000|0.6000|0.7500|#00FF00", row);
        evidence("T-17", a.getToolType() + " " + a.describeGeometry() + "; annotation: " + row);
    }

    @Test
    @DisplayName("T-18 annotate: граница — координаты 0 и 1 принимаются")
    void annotateBoundaryAccepted() {
        service.annotate(openedSession(), "rect", 0.0, 0.0, 1.0, 1.0, "#ff0000");
        String row = text(db, "SELECT x1, y1, x2, y2 FROM annotation");
        assertEquals("0.0000|0.0000|1.0000|1.0000", row);
        evidence("T-18", "rect (0,0)-(1,1) сохранена: " + row);
    }

    @Test
    @DisplayName("T-19 annotate: граница — x2 = 1.0001 отклонена, номер 9001 не израсходован")
    void annotateOutOfRange() {
        int sessionId = openedSession();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.annotate(sessionId, "line", 0.1, 0.1, 1.0001, 0.5, "#00FF00"));
        assertEquals(0, rows("annotation"));
        Annotation ok = service.annotate(sessionId, "line", 0.1, 0.1, 0.9, 0.5, "#00FF00");
        assertEquals(9001, ok.getId());
        evidence("T-19", "«" + e.getMessage() + "»; строк annotation после отказа: 0; следующая метка получила номер "
                + ok.getId());
    }

    @Test
    @DisplayName("T-20 annotate: негативный — цвет не в формате #RRGGBB")
    void annotateBadColor() {
        int sessionId = openedSession();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.annotate(sessionId, "arrow", 0.1, 0.1, 0.2, 0.2, "green"));
        assertEquals(0, rows("annotation"));
        evidence("T-20", "«" + e.getMessage() + "»; строк annotation: 0");
    }

    // ================================================================ операция 6

    @Test
    @DisplayName("T-21 close: позитивный — протокол 3001 и статус resolved записаны вместе")
    void closePositive() {
        int sessionId = openedSession();
        Protocol p = service.close(sessionId, "Заменено уплотнительное кольцо");
        String row = text(db, "SELECT protocol_id, session_id, expert_notes FROM protocol");
        assertEquals("3001|7001|Заменено уплотнительное кольцо", row);
        assertEquals("resolved", status(1001));
        evidence("T-21", "protocol: " + row + "; incident 1001: " + status(1001) + " (объект: " + p.getId() + ")");
    }

    @Test
    @DisplayName("T-22 close: негативный — пустое заключение, статус остаётся assigned, номер не израсходован")
    void closeEmptyNotes() {
        int sessionId = openedSession();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.close(sessionId, "  "));
        assertEquals(0, rows("protocol"));
        assertEquals("assigned", status(1001));
        Protocol p = service.close(sessionId, "Готово");
        assertEquals(3001, p.getId());
        evidence("T-22", "«" + e.getMessage() + "»; строк protocol: 0; incident 1001: assigned; "
                + "следующий протокол получил номер " + p.getId());
    }

    @Test
    @DisplayName("T-23 close: негативный — повторное закрытие и метка после закрытия отклонены")
    void closeTwice() {
        int sessionId = openedSession();
        service.close(sessionId, "Готово");
        IllegalStateException e1 = assertThrows(IllegalStateException.class, () -> service.close(sessionId, "ещё"));
        IllegalStateException e2 = assertThrows(IllegalStateException.class,
                () -> service.annotate(sessionId, "arrow", 0, 0, 1, 1, "#000000"));
        assertEquals(1, rows("protocol"));
        assertEquals(0, rows("annotation"));
        evidence("T-23", "«" + e1.getMessage() + "»; «" + e2.getMessage() + "»; строк protocol: 1, annotation: 0");
    }

    // ================================================================ интеграция и перезапуск

    @Test
    @DisplayName("T-24 сквозной: операции 2–6, затем «перезапуск» — состояние читается из БД")
    void endToEndAndRestart() {
        service.assignNext();
        service.openSession(4001);
        service.annotate(7001, "arrow", 0.25, 0.40, 0.60, 0.75, "#00FF00");
        service.close(7001, "Устранена утечка масла");
        SupportService after = restarted();
        String chain = after.chain().stream().filter(r -> r.incidentId() == 1001)
                .map(r -> r.status() + "|" + r.assignmentId() + "|" + r.expertId() + "|" + r.sessionId() + "|"
                        + r.annotations() + "|" + r.protocolId()).findFirst().orElseThrow();
        List<Integer> queue = after.prioritizedQueue().stream().map(Incident::getId).toList();
        assertEquals("resolved|4001|101|7001|1|3001", chain);
        assertEquals(List.of(1003, 1002, 1004), queue);
        long inconsistent = count(db, "SELECT count(*) FROM incident i "
                + "LEFT JOIN expert_assignment a ON a.incident_id = i.incident_id "
                + "LEFT JOIN webrtc_session s ON s.assignment_id = a.assignment_id "
                + "LEFT JOIN protocol p ON p.session_id = s.session_id "
                + "WHERE (i.status = 'resolved' AND p.protocol_id IS NULL) "
                + "OR (i.status = 'created' AND a.assignment_id IS NOT NULL)");
        assertEquals(0, inconsistent);
        evidence("T-24", "после перезапуска 1001: " + chain + "; очередь: " + queue + "; несогласованных строк (Q7): "
                + inconsistent);
    }

    @Test
    @DisplayName("T-25 сквозной: восстановленный из БД объект соблюдает правила (сеанс 7001 после перезапуска)")
    void restoredObjectsKeepRules() {
        service.assignNext();
        service.openSession(4001);
        SupportService after = restarted();
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> after.openSession(4001));
        evidence("T-25", "после перезапуска повторный session 4001: «" + e.getMessage() + "»");
    }
}
