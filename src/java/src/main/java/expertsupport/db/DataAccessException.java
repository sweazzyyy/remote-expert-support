package expertsupport.db;

/** Ошибка работы с БД (обёртка над SQLException), сообщение понятно пользователю. */
public class DataAccessException extends RuntimeException {

    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
