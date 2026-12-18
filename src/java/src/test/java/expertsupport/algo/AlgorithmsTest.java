package expertsupport.algo;

import expertsupport.model.Engineer;
import expertsupport.model.Equipment;
import expertsupport.model.Expert;
import expertsupport.model.Incident;
import expertsupport.model.PriorityLevel;
import expertsupport.model.Skill;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты обоих алгоритмов на известных данных (те же, что seed.sql). Без БД. */
class AlgorithmsTest {
    private final Skill compressors = new Skill(1, "компрессоры");
    private final Skill highPressure = new Skill(2, "высокое_давление");
    private final Skill electronics = new Skill(3, "электроника");
    private final Skill automation = new Skill(4, "автоматика");
    private final Skill sensors = new Skill(5, "датчики");
    private final Skill mechanics = new Skill(6, "механика");
    private final Skill motors = new Skill(7, "электродвигатели");

    private final Engineer engineer = new Engineer(201, "Инженер", "e@example.org");
    private final Equipment equipment = new Equipment(501, "S", "M", "L");

    private final List<Expert> experts = List.of(
            new Expert(101, "Петров П.П.", "p@x", List.of(compressors, highPressure), 5.0, true),
            new Expert(102, "Сидоров С.С.", "s@x", List.of(electronics, automation, sensors), 4.8, true),
            new Expert(103, "Иванов И.И.", "i@x", List.of(mechanics, motors), 4.5, false));

    private Incident incident(int id, PriorityLevel p, Skill... skills) {
        return engineer.reportIncident(id, equipment, "t" + id, "d", "c", List.of(skills), p);
    }

    private static List<Integer> ids(List<Incident> list) {
        return list.stream().map(Incident::getId).toList();
    }

    // ------------------------------------------------------------------ Алгоритм 2

    @Test
    @DisplayName("U-01 Алгоритм 2: очередь seed.sql сортируется 1003, 1001, 1002, 1004")
    void queueKnownData() {
        IncidentQueue q = new IncidentQueue();
        q.add(incident(1001, PriorityLevel.HIGH, compressors));
        q.add(incident(1002, PriorityLevel.MEDIUM, electronics));
        q.add(incident(1003, PriorityLevel.CRITICAL, motors));
        q.add(incident(1004, PriorityLevel.LOW, compressors));
        assertEquals(List.of(1003, 1001, 1002, 1004), ids(q.prioritize()));
    }

    @Test
    @DisplayName("U-02 Алгоритм 2: устойчивость — при равном весе сохраняется порядок поступления")
    void queueStable() {
        IncidentQueue q = new IncidentQueue();
        q.add(incident(1, PriorityLevel.HIGH, compressors));
        q.add(incident(2, PriorityLevel.LOW, compressors));
        q.add(incident(3, PriorityLevel.HIGH, compressors));
        q.add(incident(4, PriorityLevel.HIGH, compressors));
        assertEquals(List.of(1, 3, 4, 2), ids(q.prioritize()));
    }

    @Test
    @DisplayName("U-03 Алгоритм 2: граница — пустая очередь и очередь из одного элемента")
    void queueEmptyAndSingle() {
        assertTrue(new IncidentQueue().prioritize().isEmpty());
        IncidentQueue one = new IncidentQueue();
        one.add(incident(7, PriorityLevel.LOW, compressors));
        assertEquals(List.of(7), ids(one.prioritize()));
    }

    // ------------------------------------------------------------------ Алгоритм 1

    @ParameterizedTest(name = "U-04 Алгоритм 1 ({0}): инцидент 1001 → эксперт 101, score 205.0")
    @ValueSource(strings = {"list", "hash"})
    void bestExpertKnownData(String impl) {
        SkillMatcher m = impl.equals("list") ? new ListScanSkillMatcher() : new HashSetSkillMatcher();
        Optional<MatchResult> r = new ExpertSelector(experts, m).findBestExpert(List.of(compressors, highPressure));
        assertTrue(r.isPresent());
        assertEquals(101, r.get().getExpert().getId());
        assertEquals(205.0, r.get().getScore(), 1e-9);
    }

    @ParameterizedTest(name = "U-05 Алгоритм 1 ({0}): навыки только у неактивного эксперта → эксперт не найден")
    @ValueSource(strings = {"list", "hash"})
    void inactiveExpertSkipped(String impl) {
        SkillMatcher m = impl.equals("list") ? new ListScanSkillMatcher() : new HashSetSkillMatcher();
        assertTrue(new ExpertSelector(experts, m).findBestExpert(List.of(mechanics, motors)).isEmpty());
    }

    @Test
    @DisplayName("U-06 Алгоритм 1: граница score = 100 — одно совпадение при рейтинге 0 ещё допустимо")
    void boundaryScore100() {
        Expert zero = new Expert(1, "Z", "z@x", List.of(compressors), 0.0, true);
        Optional<MatchResult> r = new ExpertSelector(List.of(zero), new ListScanSkillMatcher())
                .findBestExpert(List.of(compressors));
        assertTrue(r.isPresent());
        assertEquals(100.0, r.get().getScore(), 1e-9);
    }

    /**
     * Контрольный пример К-1 (замечание по КТ3): требуется навык B, единственный активный
     * эксперт имеет только навык A и рейтинг 4. Правило: без совпадения хотя бы одного
     * навыка эксперт не назначается, рейтинг этого не компенсирует (score = 4 < 100).
     * Тот же пример в Python-версии — src/test_main.py, test_k1_no_matching_skill.
     */
    @ParameterizedTest(name = "U-13 К-1 ({0}): нужен навык B, у единственного эксперта навык A и рейтинг 4 → эксперт не найден")
    @ValueSource(strings = {"list", "hash"})
    void controlExampleNoMatchingSkill(String impl) {
        SkillMatcher m = impl.equals("list") ? new ListScanSkillMatcher() : new HashSetSkillMatcher();
        Skill a = new Skill(901, "A");
        Skill b = new Skill(902, "B");
        Expert only = new Expert(1, "Эксперт A", "a@x", List.of(a), 4.0, true);
        assertTrue(new ExpertSelector(List.of(only), m).findBestExpert(List.of(b)).isEmpty());
    }

    @Test
    @DisplayName("U-07 Алгоритм 1: при равном числе совпадений побеждает больший рейтинг")
    void ratingBreaksTie() {
        Expert a = new Expert(1, "A", "a@x", List.of(sensors), 4.1, true);
        Expert b = new Expert(2, "B", "b@x", List.of(sensors), 4.9, true);
        assertEquals(2, new ExpertSelector(List.of(a, b), new HashSetSkillMatcher())
                .findBestExpert(List.of(sensors)).orElseThrow().getExpert().getId());
    }
}
