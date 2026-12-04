package expertsupport.db;

/** Запись с указанным идентификатором отсутствует в БД. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
