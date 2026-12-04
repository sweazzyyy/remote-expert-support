package expertsupport.app;

import expertsupport.algo.HashSetSkillMatcher;
import expertsupport.algo.ListScanSkillMatcher;
import expertsupport.algo.SkillMatcher;
import expertsupport.db.DataAccessException;
import expertsupport.db.Database;
import expertsupport.db.NotFoundException;
import expertsupport.db.SessionRepository.ChainRow;
import expertsupport.model.Equipment;
import expertsupport.model.ExpertAssignment;
import expertsupport.model.Incident;
import expertsupport.model.Protocol;
import expertsupport.model.WebRtcSession;
import expertsupport.model.annotation.Annotation;
import expertsupport.service.SupportService;
import expertsupport.service.SupportService.AssignResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Консольный интерфейс (КТ4): разбор команд и вывод. Бизнес-логика — в SupportService и классах модели,
 * работа с данными — в пакете expertsupport.db.
 *
 * <pre>
 * demo                                        все шесть операций подряд на данных из БД (после seed.sql)
 * memory                                      демонстрация КТ3 в памяти, без БД (сверка с src/main.py)
 * create &lt;оборуд&gt; &lt;инженер&gt; &lt;приоритет&gt; &lt;навыки через запятую&gt; &lt;категория&gt; &lt;заголовок&gt; [описание]
 * queue                                       операция 2: очередь ожидающих инцидентов
 * assign [инцидент]                           операция 3: назначить эксперта
 * session &lt;назначение&gt;                        операция 4: открыть WebRTC-сеанс
 * annotate &lt;сеанс&gt; &lt;arrow|rect|line&gt; &lt;x1&gt; &lt;y1&gt; &lt;x2&gt; &lt;y2&gt; &lt;#RRGGBB&gt;   операция 5
 * close &lt;сеанс&gt; &lt;заключение&gt;                операция 6: протокол и статус resolved
 * status                                      сводка по всем инцидентам
 * Параметр --matcher=list|hash выбирает реализацию SkillMatcher (по умолчанию list).
 * </pre>
 */
public final class Main {
    private static final String LINE = "=".repeat(70);

    private Main() {
    }

    public static void main(String[] args) {
        SkillMatcher matcher = new ListScanSkillMatcher();
        List<String> rest = new ArrayList<>();
        for (String arg : args) {
            if (arg.equals("--matcher=hash")) {
                matcher = new HashSetSkillMatcher();
            } else if (arg.equals("--matcher=list")) {
                matcher = new ListScanSkillMatcher();
            } else {
                rest.add(arg);
            }
        }
        String command = rest.isEmpty() ? "demo" : rest.get(0);
        List<String> params = rest.isEmpty() ? List.of() : rest.subList(1, rest.size());

        if (command.equals("memory")) {
            InMemoryDemo.run(matcher);
            return;
        }
        try {
            SupportService service = new SupportService(Database.fromEnvironment(), matcher);
            switch (command) {
                case "demo" -> demo(service);
                case "create" -> create(service, params);
                case "queue" -> printQueue(service.prioritizedQueue());
                case "assign" -> printAssign(params.isEmpty() ? service.assignNext()
                        : service.assignIncident(intArg(params, 0, "инцидент")), service.getMatcher());
                case "session" -> printSession(service.openSession(intArg(params, 0, "назначение")));
                case "annotate" -> annotate(service, params);
                case "close" -> close(service, params);
                case "status" -> printStatus(service.chain());
                default -> throw new IllegalArgumentException("Неизвестная команда: " + command
                        + " (demo, memory, create, queue, assign, session, annotate, close, status)");
            }
        } catch (IllegalArgumentException | IllegalStateException | NotFoundException | DataAccessException e) {
            System.out.println("ОШИБКА: " + e.getMessage());
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ команды

    /** Сквозной сценарий КТ3 на данных PostgreSQL; вывод совпадает с memory и src/main.py. */
    private static void demo(SupportService service) {
        System.out.println(LINE);
        System.out.println("  СИСТЕМА УДАЛЁННОЙ ЭКСПЕРТНОЙ ПОДДЕРЖКИ (JAVA + POSTGRESQL - КТ4)");
        System.out.println(LINE);

        System.out.println("\n--- 1. ОПЕРАЦИЯ 1: КАРТОЧКИ ИНЦИДЕНТОВ (входная очередь) ---");
        for (Incident inc : service.allIncidents()) {
            if (inc.getStatus().getCode().equals("created")) {
                System.out.printf("  [ID %d] %-8s (вес %3d) - %s%n",
                        inc.getId(), inc.getPriority().getCode(), inc.getWeight(), inc.getTitle());
            }
        }
        printQueue(service.prioritizedQueue());

        AssignResult result = service.assignNext();
        printAssign(result, service.getMatcher());
        if (result.assignment().isEmpty()) {
            return;
        }
        ExpertAssignment assignment = result.assignment().get();

        WebRtcSession session = service.openSession(assignment.getId());
        printSession(session);

        printAnnotation(service.annotate(session.getId(), "arrow", 0.25, 0.40, 0.60, 0.75, "#00FF00"));

        printProtocol(service.close(session.getId(),
                "Устранена утечка масла на компрессоре ВШ-2,3/400. Рекомендация: заменить уплотнительное кольцо."));

        System.out.println("\n" + LINE);
        System.out.println("  ВСЕ ОПЕРАЦИИ И АЛГОРИТМЫ ВЫПОЛНЕНЫ");
        System.out.println(LINE);
    }

    private static void create(SupportService service, List<String> p) {
        if (p.size() < 6) {
            throw new IllegalArgumentException("create <оборудование> <инженер> <приоритет> "
                    + "<навыки через запятую> <категория> <заголовок> [описание]");
        }
        List<String> skills = Arrays.stream(p.get(3).split(",")).filter(s -> !s.isBlank()).toList();
        String description = p.size() > 6 ? String.join(" ", p.subList(6, p.size())) : p.get(5);
        Incident inc = service.createIncident(intArg(p, 0, "оборудование"), intArg(p, 1, "инженер"), p.get(2),
                p.get(5), description, p.get(4), skills);
        System.out.println("--- 1. ОПЕРАЦИЯ 1: карточка инцидента сохранена ---");
        System.out.printf("  [ID %d] %-8s (вес %3d) - %s; навыки: %s; статус: %s%n", inc.getId(),
                inc.getPriority().getCode(), inc.getWeight(), inc.getTitle(), inc.getRequiredSkills(),
                inc.getStatus());
    }

    private static void annotate(SupportService service, List<String> p) {
        if (p.size() < 7) {
            throw new IllegalArgumentException("annotate <сеанс> <arrow|rect|line> <x1> <y1> <x2> <y2> <#RRGGBB>");
        }
        printAnnotation(service.annotate(intArg(p, 0, "сеанс"), p.get(1), doubleArg(p, 2), doubleArg(p, 3),
                doubleArg(p, 4), doubleArg(p, 5), p.get(6)));
    }

    private static void close(SupportService service, List<String> p) {
        if (p.size() < 2) {
            throw new IllegalArgumentException("close <сеанс> <заключение>");
        }
        printProtocol(service.close(intArg(p, 0, "сеанс"), String.join(" ", p.subList(1, p.size()))));
    }

    // ------------------------------------------------------------------ вывод

    private static void printQueue(List<Incident> queue) {
        System.out.println("\n--- 2. ОПЕРАЦИЯ 2 / АЛГОРИТМ 2: приоритизация очереди (Merge Sort, O(n log n)) ---");
        if (queue.isEmpty()) {
            System.out.println("  Очередь пуста: нет инцидентов в статусе created.");
        }
        int rank = 1;
        for (Incident inc : queue) {
            System.out.printf("  Ранг %d: [ID %d] вес %3d -> %s%n", rank++, inc.getId(), inc.getWeight(),
                    inc.getTitle());
        }
    }

    private static void printAssign(AssignResult result, SkillMatcher matcher) {
        System.out.println("\n--- 3. ОПЕРАЦИЯ 3 / АЛГОРИТМ 1: подбор эксперта (" + matcher.complexity() + ") ---");
        for (int id : result.withoutExpert()) {
            System.out.printf("  [ID %d] эксперт не найден -> инцидент остаётся в очереди ожидания%n", id);
        }
        if (result.assignment().isEmpty()) {
            System.out.println("  Нет инцидентов, для которых доступен эксперт.");
            return;
        }
        ExpertAssignment a = result.assignment().get();
        Incident inc = a.getIncident();
        Equipment eq = inc.getEquipment();
        System.out.printf("  Инцидент [ID %d] «%s» (%s, %s)%n", inc.getId(), inc.getTitle(), eq.getModel(),
                eq.getLocation());
        System.out.printf("  Назначен эксперт: %s (ID %d), score = %s%n", a.getExpert().getFullName(),
                a.getExpert().getId(), a.getScore());
    }

    private static void printSession(WebRtcSession s) {
        System.out.println("\n--- 4. ОПЕРАЦИЯ 4: установление WebRTC P2P-сессии ---");
        System.out.printf("  Сессия [ID %d], назначение %d, комната %s%n", s.getId(), s.getAssignment().getId(),
                s.getRoomId());
        System.out.println("  Качество связи: " + s.getQuality());
    }

    private static void printAnnotation(Annotation mark) {
        System.out.println("\n--- 5. ОПЕРАЦИЯ 5: AR-аннотация эксперта ---");
        System.out.printf("  Метка [ID %d]: '%s' %s, цвет %s%n", mark.getId(), mark.getToolType(),
                mark.describeGeometry(), mark.getColor());
    }

    private static void printProtocol(Protocol protocol) {
        System.out.println("\n--- 6. ОПЕРАЦИЯ 6: протокол заключения ---");
        System.out.printf("  Протокол [ID %d] по сессии %d%n", protocol.getId(), protocol.getSession().getId());
        System.out.println("  Заключение: " + protocol.getExpertNotes());
        System.out.println("  Статус инцидента: " + protocol.getSession().getAssignment().getIncident().getStatus()
                + ", закрыт: " + protocol.getClosedAt());
    }

    private static void printStatus(List<ChainRow> rows) {
        System.out.println("Инцидент | статус   | назначение (эксперт) | сеанс | метки | протокол | заголовок");
        for (ChainRow r : rows) {
            System.out.printf("%8d | %-8s | %-20s | %5s | %5d | %8s | %s%n", r.incidentId(), r.status(),
                    r.assignmentId() == null ? "-" : r.assignmentId() + " (" + r.expertId() + ")",
                    r.sessionId() == null ? "-" : r.sessionId(), r.annotations(),
                    r.protocolId() == null ? "-" : r.protocolId(), r.title());
        }
    }

    // ------------------------------------------------------------------ разбор аргументов

    private static int intArg(List<String> p, int index, String name) {
        if (p.size() <= index) {
            throw new IllegalArgumentException("Не указан параметр: " + name);
        }
        try {
            return Integer.parseInt(p.get(index));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Параметр «" + name + "» должен быть целым числом: " + p.get(index));
        }
    }

    private static double doubleArg(List<String> p, int index) {
        try {
            return Double.parseDouble(p.get(index));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Координата должна быть числом: " + p.get(index));
        }
    }
}
