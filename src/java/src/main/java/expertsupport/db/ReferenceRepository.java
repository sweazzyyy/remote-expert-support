package expertsupport.db;

import expertsupport.model.Engineer;
import expertsupport.model.Equipment;
import expertsupport.model.Expert;
import expertsupport.model.Skill;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Справочные данные: навыки, оборудование, инженеры, эксперты с навыками. */
public class ReferenceRepository {

    public Map<Integer, Skill> loadSkills(Connection c) {
        Map<Integer, Skill> skills = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT skill_id, name FROM skill ORDER BY skill_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                skills.put(rs.getInt(1), new Skill(rs.getInt(1), rs.getString(2)));
            }
            return skills;
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения навыков: " + e.getMessage(), e);
        }
    }

    /** Навыки по названиям; неизвестное название — NotFoundException. */
    public List<Skill> findSkillsByName(Connection c, List<String> names) {
        Map<String, Skill> byName = new LinkedHashMap<>();
        for (Skill s : loadSkills(c).values()) {
            byName.put(s.getName(), s);
        }
        List<Skill> result = new ArrayList<>();
        for (String name : names) {
            Skill skill = byName.get(name.trim());
            if (skill == null) {
                throw new NotFoundException("Навык «" + name.trim() + "» отсутствует в справочнике skill");
            }
            result.add(skill);
        }
        return result;
    }

    public Equipment findEquipment(Connection c, int id) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT equipment_id, serial_num, model, location FROM equipment WHERE equipment_id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new NotFoundException("Оборудование " + id + " не найдено");
                }
                return new Equipment(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4));
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения оборудования: " + e.getMessage(), e);
        }
    }

    public Engineer findEngineer(Connection c, int id) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT user_id, full_name, email FROM app_user WHERE user_id = ? AND role = 'engineer'")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new NotFoundException("Инженер " + id + " не найден");
                }
                return new Engineer(rs.getInt(1), rs.getString(2), rs.getString(3));
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения пользователя: " + e.getMessage(), e);
        }
    }

    /** Все эксперты (активные и неактивные) с навыками — вход Алгоритма 1. */
    public List<Expert> loadExperts(Connection c) {
        Map<Integer, Skill> skills = loadSkills(c);
        Map<Integer, List<Skill>> skillsByUser = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT user_id, skill_id FROM user_skill ORDER BY user_id, skill_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                skillsByUser.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>()).add(skills.get(rs.getInt(2)));
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения навыков экспертов: " + e.getMessage(), e);
        }
        List<Expert> experts = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT user_id, full_name, email, rating, is_active FROM app_user "
                        + "WHERE role = 'expert' ORDER BY user_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int id = rs.getInt(1);
                experts.add(new Expert(id, rs.getString(2), rs.getString(3),
                        skillsByUser.getOrDefault(id, List.of()), rs.getDouble(4), rs.getBoolean(5)));
            }
            return experts;
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка чтения экспертов: " + e.getMessage(), e);
        }
    }

    public Expert findExpert(Connection c, int id) {
        for (Expert expert : loadExperts(c)) {
            if (expert.getId() == id) {
                return expert;
            }
        }
        throw new NotFoundException("Эксперт " + id + " не найден");
    }
}
