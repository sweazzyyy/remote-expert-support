package expertsupport.service;

import expertsupport.db.Database;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Вспомогательные методы интеграционных тестов: сброс БД скриптами db/schema.sql и db/seed.sql,
 * проверочные запросы и журнал фактических результатов target/test-evidence.txt.
 */
final class DbTestSupport {
    static final Path DB_DIR = Path.of("..", "..", "db");
    private static final Path EVIDENCE = Path.of("target", "test-evidence.txt");

    private DbTestSupport() {
    }

    static boolean enabled() {
        return Boolean.parseBoolean(System.getProperty("it.db", "false"));
    }

    /** Исходное состояние для каждого сценария: схема пересоздаётся, загружаются данные seed.sql. */
    static void reset(Database db) {
        try (Connection c = db.connect(); Statement st = c.createStatement()) {
            for (String file : List.of("schema.sql", "seed.sql")) {
                for (String sql : statements(Files.readString(DB_DIR.resolve(file), StandardCharsets.UTF_8))) {
                    st.execute(sql);
                }
            }
        } catch (IOException | SQLException e) {
            throw new IllegalStateException("Не удалось сбросить БД: " + e.getMessage(), e);
        }
    }

    /** Разбор SQL-скрипта: строки-комментарии отбрасываются, команды разделяются «;» в конце строки. */
    static List<String> statements(String script) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : script.split("\\R")) {
            if (line.strip().startsWith("--") || line.isBlank()) {
                continue;
            }
            current.append(line).append('\n');
            if (line.stripTrailing().endsWith(";")) {
                String sql = current.toString().strip();
                result.add(sql.substring(0, sql.length() - 1));
                current.setLength(0);
            }
        }
        return result;
    }

    static long count(Database db, String sql, Object... params) {
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    static String text(Database db, String sql, Object... params) {
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                StringBuilder sb = new StringBuilder();
                int cols = rs.getMetaData().getColumnCount();
                while (rs.next()) {
                    if (sb.length() > 0) {
                        sb.append("; ");
                    }
                    for (int i = 1; i <= cols; i++) {
                        sb.append(i > 1 ? "|" : "").append(rs.getString(i));
                    }
                }
                return sb.toString();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    static void execute(Database db, String sql) {
        try (Connection c = db.connect(); Statement st = c.createStatement()) {
            st.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Запись фактического результата сценария (переносится в tests/test_cases.md). */
    static void evidence(String id, String fact) {
        try {
            Files.createDirectories(EVIDENCE.getParent());
            Files.writeString(EVIDENCE, id + " | " + fact + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
