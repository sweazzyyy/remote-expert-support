package expertsupport.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Параметры подключения к PostgreSQL. Пароль в коде и в репозитории не хранится:
 * значения берутся из переменных окружения RES_DB_URL, RES_DB_USER, RES_DB_PASSWORD,
 * а если их нет — из локального файла db.properties (он в .gitignore,
 * образец — db.properties.example). Путь к файлу можно задать в RES_DB_CONFIG.
 */
public final class Database {
    private final String url;
    private final String user;
    private final String password;

    public Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public static Database fromEnvironment() {
        Properties file = new Properties();
        String configPath = System.getenv().getOrDefault("RES_DB_CONFIG", "db.properties");
        Path path = Path.of(configPath);
        if (Files.isRegularFile(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                file.load(in);
            } catch (IOException e) {
                throw new DataAccessException("Не удалось прочитать " + path.toAbsolutePath(), e);
            }
        }
        String url = value("RES_DB_URL", file, "url");
        String user = value("RES_DB_USER", file, "user");
        String password = value("RES_DB_PASSWORD", file, "password");
        if (url == null || user == null) {
            throw new DataAccessException("Не заданы параметры подключения: создайте db.properties по образцу "
                    + "db.properties.example или задайте RES_DB_URL, RES_DB_USER, RES_DB_PASSWORD", null);
        }
        return new Database(url, user, password == null ? "" : password);
    }

    private static String value(String env, Properties file, String key) {
        String fromEnv = System.getenv(env);
        return fromEnv != null && !fromEnv.isBlank() ? fromEnv : file.getProperty(key);
    }

    public Connection connect() {
        try {
            return DriverManager.getConnection(url, user, password);
        } catch (SQLException e) {
            throw new DataAccessException("Нет подключения к БД " + url + ": " + e.getMessage(), e);
        }
    }

    public String getUrl() {
        return url;
    }
}
