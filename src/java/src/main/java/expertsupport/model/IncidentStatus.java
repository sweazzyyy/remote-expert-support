package expertsupport.model;

/** Статус инцидента (атрибут INCIDENT.status). */
public enum IncidentStatus {
    CREATED("created"),
    ASSIGNED("assigned"),
    RESOLVED("resolved");

    private final String code;

    IncidentStatus(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    /** Статус по коду из БД (столбец incident.status). */
    public static IncidentStatus fromCode(String code) {
        for (IncidentStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        throw new IllegalArgumentException("Неизвестный статус инцидента: " + code);
    }

    @Override
    public String toString() {
        return code;
    }
}
