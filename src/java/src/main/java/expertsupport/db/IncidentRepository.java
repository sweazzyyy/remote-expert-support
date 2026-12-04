package expertsupport.db;

import expertsupport.model.Engineer;
import expertsupport.model.Equipment;
import expertsupport.model.Incident;
import expertsupport.model.IncidentStatus;
import expertsupport.model.PriorityLevel;
import expertsupport.model.Skill;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Таблицы incident и incident_skill. */
public class IncidentRepository {
    private static final String SELECT_INCIDENT =
            "SELECT i.incident_id, i.title, i.description, i.category, i.priority_level, i.status, i.created_at, "
                    + "e.equipment_id, e.serial_num, e.model, e.location, "
                    + "u.user_id, u.full_name, u.email "
                    + "FROM incident i "
                    + "JOIN equipment e ON e.equipment_id = i.equipment_id "
                    + "JOIN app_user u ON u.user_id = i.engineer_id ";

    private final ReferenceRepository references;

    public IncidentRepository(ReferenceRepository references) {
        this.references = references;
    }

    /** Следующее значение последовательности IDENTITY: идентификатор нужен объекту до вставки. */
    public static int nextId(Connection c, String table, String column) {
        try (PreparedStatement ps = c.prepareStatement("SELECT nextval(pg_get_serial_sequence(?, ?))")) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return Math.toIntExact(rs.getLong(1));
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка получения идентификатора: " + e.getMessage(), e);
        }
    }

    /** Инциденты, ожидающие эксперта (status = 'created'), в порядке поступления. */
    public List<Incident> findWaiting(Connection c) {
        return query(c, SELECT_INCIDENT + "WHERE i.status = ? ORDER BY i.incident_id",
                IncidentStatus.CREATED.getCode());
    }

    public List<Incident> findAll(Connection c) {
        return query(c, SELECT_INCIDENT + "ORDER BY i.incident_id", null);
    }

    public Incident findById(Connection c, int id) {
        try (PreparedStatement ps = c.prepareStatement(SELECT_INCIDENT + "WHERE i.incident_id = ?")) {
            ps.setInt(1, id);
            List<Incident> found = read(c, ps);
            if (found.isEmpty()) {
                throw new NotFoundException("Инцидент " + id + " не найден");
            }
            return found.get(0);
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения инцидента: " + e.getMessage(), e);
        }
    }

    /** Блокировка строки инцидента до конца транзакции и чтение его текущего статуса. */
    public IncidentStatus lockStatus(Connection c, int id) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT status FROM incident WHERE incident_id = ? FOR UPDATE")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new NotFoundException("Инцидент " + id + " не найден");
                }
                return IncidentStatus.fromCode(rs.getString(1));
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка блокировки инцидента: " + e.getMessage(), e);
        }
    }

    public void insert(Connection c, Incident incident) {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO incident (incident_id, equipment_id, engineer_id, priority_level, title, "
                        + "description, category, status, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setInt(1, incident.getId());
            ps.setInt(2, incident.getEquipment().getId());
            ps.setInt(3, incident.getEngineer().getId());
            ps.setString(4, incident.getPriority().getCode());
            ps.setString(5, incident.getTitle());
            ps.setString(6, incident.getDescription());
            ps.setString(7, incident.getCategory());
            ps.setString(8, incident.getStatus().getCode());
            ps.setObject(9, incident.getCreatedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка сохранения инцидента: " + e.getMessage(), e);
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO incident_skill (incident_id, skill_id) VALUES (?, ?)")) {
            for (Skill skill : incident.getRequiredSkills()) {
                ps.setInt(1, incident.getId());
                ps.setInt(2, skill.getId());
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка сохранения навыков инцидента: " + e.getMessage(), e);
        }
    }

    public void updateStatus(Connection c, int id, IncidentStatus status) {
        try (PreparedStatement ps = c.prepareStatement("UPDATE incident SET status = ? WHERE incident_id = ?")) {
            ps.setString(1, status.getCode());
            ps.setInt(2, id);
            if (ps.executeUpdate() != 1) {
                throw new NotFoundException("Инцидент " + id + " не найден");
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка изменения статуса инцидента: " + e.getMessage(), e);
        }
    }

    private List<Incident> query(Connection c, String sql, String param) {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (param != null) {
                ps.setString(1, param);
            }
            return read(c, ps);
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения инцидентов: " + e.getMessage(), e);
        }
    }

    private List<Incident> read(Connection c, PreparedStatement ps) throws SQLException {
        Map<Integer, List<Skill>> skills = loadIncidentSkills(c);
        List<Incident> result = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int id = rs.getInt("incident_id");
                Equipment equipment = new Equipment(rs.getInt("equipment_id"), rs.getString("serial_num"),
                        rs.getString("model"), rs.getString("location"));
                Engineer engineer = new Engineer(rs.getInt("user_id"), rs.getString("full_name"),
                        rs.getString("email"));
                result.add(Incident.restore(id, equipment, engineer, rs.getString("title"),
                        rs.getString("description"), rs.getString("category"), skills.getOrDefault(id, List.of()),
                        PriorityLevel.fromCode(rs.getString("priority_level")),
                        IncidentStatus.fromCode(rs.getString("status")),
                        rs.getObject("created_at", LocalDateTime.class)));
            }
        }
        return result;
    }

    private Map<Integer, List<Skill>> loadIncidentSkills(Connection c) throws SQLException {
        Map<Integer, Skill> all = references.loadSkills(c);
        Map<Integer, List<Skill>> result = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT incident_id, skill_id FROM incident_skill ORDER BY incident_id, skill_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>()).add(all.get(rs.getInt(2)));
            }
        }
        return result;
    }
}
