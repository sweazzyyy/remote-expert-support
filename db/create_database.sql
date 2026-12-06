-- =====================================================================
-- Создание пользователя и базы для приложения. Выполняется ОДИН раз
-- администратором PostgreSQL. Пароль не хранится в файле — он передаётся
-- переменной psql при запуске:
--   psql -U postgres -v app_password='ваш_пароль' -f db/create_database.sql
-- Затем: schema.sql и seed.sql от имени res_app (см. src/java/README.md).
-- =====================================================================

-- файл в UTF-8: явно задаём кодировку клиента (в русской Windows psql по умолчанию WIN1251)
SET client_encoding = 'UTF8';

CREATE ROLE res_app LOGIN PASSWORD :'app_password';
CREATE DATABASE remote_expert OWNER res_app ENCODING 'UTF8' TEMPLATE template0;
