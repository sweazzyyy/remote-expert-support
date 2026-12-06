package expertsupport.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Сущность INCIDENT; требуемые навыки — связь INCIDENT_SKILL. */
public class Incident {
    private final int id;
    private final Equipment equipment;
    private final Engineer engineer;
    private final String title;
    private final String description;
    private final String category;
    private final List<Skill> requiredSkills;
    private final PriorityLevel priority;
    private final LocalDateTime createdAt;
    private IncidentStatus status;

    Incident(int id, Equipment equipment, Engineer engineer, String title, String description, String category,
             List<Skill> requiredSkills, PriorityLevel priority) {
        this(id, equipment, engineer, title, description, category, requiredSkills, priority,
                IncidentStatus.CREATED, LocalDateTime.now());
    }

    private Incident(int id, Equipment equipment, Engineer engineer, String title, String description,
                     String category, List<Skill> requiredSkills, PriorityLevel priority,
                     IncidentStatus status, LocalDateTime createdAt) {
        checkRequiredSkills(requiredSkills);
        this.id = id;
        this.equipment = equipment;
        this.engineer = engineer;
        this.title = title;
        this.description = description;
        this.category = category;
        // повторяющиеся навыки отбрасываются с сохранением порядка:
        // в модели данных пара (incident_id, skill_id) в INCIDENT_SKILL уникальна
        this.requiredSkills = new ArrayList<>(new LinkedHashSet<>(requiredSkills));
        this.priority = priority;
        this.createdAt = createdAt;
        this.status = status;
    }

    /**
     * Восстановление инцидента, прочитанного из БД (статус и время создания — из таблицы).
     * Для создания нового инцидента используется Engineer.reportIncident().
     */
    public static Incident restore(int id, Equipment equipment, Engineer engineer, String title,
                                   String description, String category, List<Skill> requiredSkills,
                                   PriorityLevel priority, IncidentStatus status, LocalDateTime createdAt) {
        return new Incident(id, equipment, engineer, title, description, category, requiredSkills, priority,
                status, createdAt);
    }

    /**
     * Фиксация результата подбора эксперта (EXPERT_ASSIGNMENT).
     * В процедурной версии — функция create_assignment().
     * Назначить эксперта можно только на новый инцидент (статус CREATED).
     */
    public ExpertAssignment assignTo(int assignmentId, Expert expert, double score) {
        checkCanAssign();
        status = IncidentStatus.ASSIGNED;
        return new ExpertAssignment(assignmentId, this, expert, score);
    }

    /** Правило операции 3: эксперта назначают только на инцидент в статусе CREATED. */
    public void checkCanAssign() {
        if (status != IncidentStatus.CREATED) {
            throw new IllegalStateException("Инцидент " + id + " уже в статусе " + status
                    + ", повторное назначение эксперта невозможно");
        }
    }

    /** Правило операции 1: инцидент требует хотя бы один навык. */
    public static void checkRequiredSkills(List<Skill> requiredSkills) {
        if (requiredSkills == null || requiredSkills.isEmpty()) {
            throw new IllegalArgumentException("Инцидент должен требовать хотя бы один навык");
        }
    }

    void markResolved() {
        status = IncidentStatus.RESOLVED;
    }

    public int getWeight() {
        return priority.getWeight();
    }

    public int getId() {
        return id;
    }

    public Equipment getEquipment() {
        return equipment;
    }

    public Engineer getEngineer() {
        return engineer;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getCategory() {
        return category;
    }

    public List<Skill> getRequiredSkills() {
        return Collections.unmodifiableList(requiredSkills);
    }

    public PriorityLevel getPriority() {
        return priority;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public IncidentStatus getStatus() {
        return status;
    }
}
