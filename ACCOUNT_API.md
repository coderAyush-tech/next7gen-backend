# Student and teacher account API

All requests and responses use JSON over HTTPS. The existing admin login returns
an admin bearer token. Send it as `Authorization: Bearer <admin-token>` when
creating accounts. Account creation returns HTTP 201 with exactly
`credentialId` and `temporaryPassword`, and `Cache-Control: no-store`. Show the
temporary password once to the administrator through a secure channel; do not
log or persist it in the frontend. The backend stores only a BCrypt hash.

* `POST /api/admin/students`: `fullName`, `email`, `phone`, `course`, `batch`,
  `enrollmentDate`, `address`, `notes`.
* `POST /api/admin/teachers`: `fullName`, `email`, `phone`, `subjects`,
  `qualification`, `joiningDate`, `address`, `notes`. `subjects` accepts a
  string or an array of strings.
* `POST /api/student/login`: JSON `studentId` and `password`.
* `POST /api/teacher/login`: JSON `teacherId` and `password`.

Login returns `{ "token": "...", "tokenType": "Bearer" }`. Use that token
in the Authorization header for `GET /api/student/me` or `GET /api/teacher/me`.
Each profile contains its creation fields plus `studentId` or `teacherId` and
never the password hash. Invalid credentials return 401; a missing, invalid, or
wrong-role token returns 403. Account validation errors return 400 with an
`errors` map. The account endpoints require name, valid email, and phone.

`http://localhost:5173` and `https://nexts7ge.netlify.app` are permitted for
CORS alongside the origins configured in `CORS_ALLOWED_ORIGINS`. Existing
subject-only admin JWTs remain accepted only while their subject is the master
admin or an existing admin account. Student and teacher JWTs cannot access
admin endpoints or the protected admissions list.

Passwords generated here are temporary credentials, but no password change,
reset, forced-rotation, or account lockout endpoint is implemented yet. Add
those controls before relying on this flow for production user onboarding.
