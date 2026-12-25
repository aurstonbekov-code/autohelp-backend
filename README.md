# AutoHelp KG — бэкенд

## Запуск (нужен только Docker)
1. Скопируйте `.env.example` в `.env`, поменяйте пароль и секрет.
2. `docker compose up --build` (во время сборки сами запускаются тесты).
3. Откройте http://localhost:8080/swagger-ui.html

## Проверка в Swagger
1. `POST /dev/token` три раза: user=c1 role=customer; user=d1 role=provider; user=boss role=admin.
2. Кнопка Authorize: вставьте нужный token (без слова Bearer).
3. d1: `PUT /api/providers/me`. c1: `POST /api/orders`. d1: `PUT /api/orders/{id}/offer`.
4. c1: `POST .../accept` (цена фиксированная, смотрите `GET /api/prices`).
5. d1: `POST .../status` по очереди enroute, inprogress, completed.
6. boss: `GET /api/admin/settlements` — там заказы и доли.

Цены услуг меняются в `.env` (PRICE_TOW и другие).

## Для КарПал
- Вход делает ваш сервер и подписывает JWT (HS256, общий JWT_SECRET): `sub` — id пользователя, `role` — customer | provider | admin, `exp` — срок.
- Секрет хранится только на сервере, в приложение его не класть.
- В бою: `DEV_TOKENS=false`, HTTPS перед сервисом, регулярные копии базы.

## Чего пока нет
SMS (вход у партнёра), онлайн-оплата, push, проверка исполнителей, учёт возвратов.
