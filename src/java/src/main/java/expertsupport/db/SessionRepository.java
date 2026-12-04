package expertsupport.db;

import expertsupport.model.Expert;
import expertsupport.model.ExpertAssignment;
import expertsupport.model.Incident;
import expertsupport.model.Protocol;
import expertsupport.model.WebRtcSession;
import expertsupport.model.annotation.Annotation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Таблицы expert_assignment, webrtc_session, annotation, protocol. */
public class SessionRepository {
    private final ReferenceRepository references;
    private final IncidentRepository incidents;

    public SessionRepository(ReferenceRepository references, IncidentRepository incidents) {
        this.references = references;
        this.incidents = incidents;
    }

    // ------------------------------------------------------------------ назначение

    public void insertAssignment(Connection c, ExpertAssignment a) {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO expert_assignment (assignment_id, incident_id, expert_id, score, assigned_at) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setInt(1, a.getId());
            ps.setInt(2, a.getIncident().getId());
            ps.setInt(3, a.getExpert().getId());
            ps.setDouble(4, a.getScore());
            ps.setObject(5, a.getAssignedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка сохранения назначения: " + e.getMessage(), e);
        }
    }

    /** Назначение вместе с сеансом и протоколом, если они уже есть. */
    public ExpertAssignment findAssignment(Connection c, int assignmentId) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT a.incident_id, a.expert_id, a.score, a.assigned_at "
                        + "FROM expert_assignment a WHERE a.assignment_id = ?")) {
            ps.setInt(1, assignmentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new NotFoundException("Назначение " + assignmentId + " не найдено");
                }
                Incident incident = incidents.findById(c, rs.getInt(1));
                Expert expert = references.findExpert(c, rs.getInt(2));
                ExpertAssignment assignment = ExpertAssignment.restore(assignmentId, incident, expert,
                        rs.getDouble(3), rs.getObject(4, LocalDateTime.class));
                restoreSession(c, assignment);
                return assignment;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения назначения: " + e.getMessage(), e);
        }
    }

    private void restoreSession(Connection c, ExpertAssignment assignment) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT s.session_id, s.room_id, s.quality, s.established_at, "
                        + "p.protocol_id, p.expert_notes, p.closed_at "
                        + "FROM webrtc_session s LEFT JOIN protocol p ON p.session_id = s.session_id "
                        + "WHERE s.assignment_id = ?")) {
            ps.setInt(1, assignment.getId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    WebRtcSession session = WebRtcSession.restore(rs.getInt(1), assignment, rs.getString(2),
                            rs.getString(3), rs.getObject(4, LocalDateTime.class));
                    int protocolId = rs.getInt(5);
                    if (!rs.wasNull()) {
                        Protocol.restore(protocolId, session, rs.getString(6),
                                rs.getObject(7, LocalDateTime.class));
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ сеанс

    public void insertSession(Connection c, WebRtcSession s) {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO webrtc_session (session_id, assignment_id, room_id, quality, established_at) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setInt(1, s.getId());
            ps.setInt(2, s.getAssignment().getId());
            ps.setString(3, s.getRoomId());
            ps.setString(4, s.getQuality());
            ps.setObject(5, s.getEstablishedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка сохранения сеанса: " + e.getMessage(), e);
        }
    }

    public WebRtcSession findSession(Connection c, int sessionId) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT assignment_id FROM webrtc_session WHERE session_id = ?")) {
            ps.setInt(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new NotFoundException("Сеанс " + sessionId + " не найден");
                }
                return findAssignment(c, rs.getInt(1)).getSession();
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения сеанса: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ метка и протокол

    public void insertAnnotation(Connection c, int sessionId, Annotation a) {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO annotation (annotation_id, session_id, tool_type, x1, y1, x2, y2, color, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setInt(1, a.getId());
            ps.setInt(2, sessionId);
            ps.setString(3, a.getToolType());
            ps.setDouble(4, a.getX1());
            ps.setDouble(5, a.getY1());
            ps.setDouble(6, a.getX2());
            ps.setDouble(7, a.getY2());
            ps.setString(8, a.getColor());
            ps.setObject(9, a.getCreatedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка сохранения AR-метки: " + e.getMessage(), e);
        }
    }

    public void insertProtocol(Connection c, Protocol p) {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO protocol (protocol_id, session_id, expert_notes, closed_at) VALUES (?, ?, ?, ?)")) {
            ps.setInt(1, p.getId());
            ps.setInt(2, p.getSession().getId());
            ps.setString(3, p.getExpertNotes());
            ps.setObject(4, p.getClosedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка сохранения протокола: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ сводка для команды status

    /** Строка сводки: инцидент и, если есть, его назначение, сеанс, число меток, протокол. */
    public record ChainRow(int incidentId, String status, String title, Integer assignmentId, Integer expertId,
                           Integer sessionId, int annotations, Integer protocolId) {
    }

    public List<ChainRow> chain(Connection c) {
        String sql = "SELECT i.incident_id, i.status, i.title, a.assignment_id, a.expert_id, s.session_id, "
                + "(SELECT count(*) FROM annotation an WHERE an.session_id = s.session_id) AS annotations, "
                + "p.protocol_id "
                + "FROM incident i "
                + "LEFT JOIN expert_assignment a ON a.incident_id = i.incident_id "
                + "LEFT JOIN webrtc_session s ON s.assignment_id = a.assignment_id "
                + "LEFT JOIN protocol p ON p.session_id = s.session_id "
                + "ORDER BY i.incident_id";
        List<ChainRow> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new ChainRow(rs.getInt(1), rs.getString(2), rs.getString(3), intOrNull(rs, 4),
                        intOrNull(rs, 5), intOrNull(rs, 6), rs.getInt(7), intOrNull(rs, 8)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения сводки: " + e.getMessage(), e);
        }
    }

    private static Integer intOrNull(ResultSet rs, int column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
