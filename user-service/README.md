# User Service

Customer profile and delivery address. Spring Boot, PostgreSQL, Flyway.

Registration, login, passwords, roles and email live in Keycloak.

## Data

- The profile id is the Keycloak user id (`sub`).
- Stored here: first name, last name, phone, and one address (city, address line, postal code).
- Email is not stored here. It is read from the token.
- A profile row is created on the first update.

## API

All endpoints require an authenticated user and work only with their own data.

| Method and path             | Description                                  |
|-----------------------------|----------------------------------------------|
| `GET /api/users/me`         | Profile with address                         |
| `PUT /api/users/me`         | Update profile, optionally email and address |
| `GET /api/users/me/address` | Address                                      |
| `PUT /api/users/me/address` | Update address                               |

- `PUT /api/users/me` replaces the name and phone fields. An empty `email` or a missing `address` leaves them unchanged.
- Phone is in E.164 format, for example `+380501234567`.
- A non-empty address needs both city and address line.

## Email change

The service updates the user through the Keycloak Admin API with its own client credentials token. The new email appears
in tokens issued after the change.

Error codes include `EMAIL_ALREADY_USED`, `VALIDATION_FAILED` and `UPSTREAM_ERROR`.

## Configuration

| Variable                                                                           | Description                                                   |
|------------------------------------------------------------------------------------|---------------------------------------------------------------|
| `USER_DB_HOST`, `USER_DB_PORT`, `USER_DB_NAME`, `USER_DB_USER`, `USER_DB_PASSWORD` | PostgreSQL                                                    |
| `KEYCLOAK_ADMIN_URL`                                                               | Admin API base, `http://keycloak:8080/admin/realms/ecommerce` |
| `KEYCLOAK_TOKEN_URI`, `USER_SERVICE_SECRET`                                        | Service token                                                 |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI`                                                | Token validation                                              |