package expertsupport.model;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Модульные тесты бизнес-правил классов модели. Без БД. */
class DomainRulesTest {
    private final Skill skill = new Skill(1, "компрессоры");
    private final Engineer engineer = new Engineer(201, "Инженер", "e@x");
    private final Equipment equipment = new Equipment(501, "S", "M", "L");
    private final Expert expert = new Expert(101, "Петров", "p@x", List.of(skill), 5.0, true);
    private Incident incident;

    @BeforeEach
    void setUp() {
        incident = engineer.reportIncident(1, equipment, "t", "d", "c", List.of(skill), PriorityLevel.HIGH);
    }

    @Test
    @DisplayName("U-08 Операция 1: инцидент без навыков отклоняется; повторы навыков удаляются")
    void incidentSkills() {
        assertThrows(IllegalArgumentException.class, () -> engineer.reportIncident(2, equipment, "t", "d", "c",
                List.of(), PriorityLevel.LOW));
        Incident dup = engineer.reportIncident(3, equipment, "t", "d", "c", List.of(skill, skill), PriorityLevel.LOW);
        assertEquals(1, dup.getRequiredSkills().size());
    }

    @Test
    @DisplayName("U-09 Операция 3: повторное назначение запрещено, статус не меняется")
    void assignOnlyOnce() {
        incident.assignTo(1, expert, 105);
        assertThrows(IllegalStateException.class, () -> incident.assignTo(2, expert, 105));
        assertEquals(IncidentStatus.ASSIGNED, incident.getStatus());
    }

    @Test
    @DisplayName("U-10 Операция 4: второй сеанс по назначению запрещён")
    void oneSessionPerAssignment() {
        ExpertAssignment a = incident.assignTo(1, expert, 105);
        a.openSession(1);
        assertThrows(IllegalStateException.class, () -> a.openSession(2));
    }

    @Test
    @DisplayName("U-11 Операция 5: координаты 0 и 1 допустимы, 1.0001 и -0.0001 — нет; цвет только #RRGGBB")
    void annotationBounds() {
        WebRtcSession s = incident.assignTo(1, expert, 105).openSession(1);
        assertDoesNotThrow(() -> s.addAnnotation(1, "rect", 0.0, 0.0, 1.0, 1.0, "#00ff00"));
        assertThrows(IllegalArgumentException.class, () -> s.addAnnotation(2, "line", 0, 0, 1.0001, 0.5, "#00FF00"));
        assertThrows(IllegalArgumentException.class, () -> s.addAnnotation(3, "line", -0.0001, 0, 0.5, 0.5, "#00FF00"));
        assertThrows(IllegalArgumentException.class, () -> s.addAnnotation(4, "arrow", 0, 0, 0.5, 0.5, "green"));
        assertThrows(IllegalArgumentException.class, () -> s.addAnnotation(5, "circle", 0, 0, 0.5, 0.5, "#00FF00"));
        assertEquals(1, s.getAnnotations().size());
    }

    @Test
    @DisplayName("U-12 Операция 6: пустое заключение и повторное закрытие отклоняются; метка после закрытия запрещена")
    void closeRules() {
        WebRtcSession s = incident.assignTo(1, expert, 105).openSession(1);
        assertThrows(IllegalArgumentException.class, () -> s.close(1, "   "));
        assertEquals(IncidentStatus.ASSIGNED, incident.getStatus());
        s.close(1, "Готово");
        assertEquals(IncidentStatus.RESOLVED, incident.getStatus());
        assertThrows(IllegalStateException.class, () -> s.close(2, "ещё"));
        assertThrows(IllegalStateException.class, () -> s.addAnnotation(1, "arrow", 0, 0, 1, 1, "#000000"));
    }
}
