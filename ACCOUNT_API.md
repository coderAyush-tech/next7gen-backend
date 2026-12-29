# Student and teacher account API

All requests and responses use JSON over HTTPS. The existing admin login returns
an admin bearer token. Send it as `Authorization: Bearer <admin-token>` when
creating accounts. After insertion the server sends the login ID, temporary password
and portal link only to the registered email. HTTP 201 returns credentialId,
temporaryPassword and emailSent with Cache-Control set to no-store. A false
emailSent means sending was not confirmed. Share the issued credentials securely
without creating another account. Use BCrypt for login verification. Never persist passwords in the browser.
New student and teacher accounts also have an authenticated, encrypted temporary credential until
password change or reset. Set PORTAL_CREDENTIAL_KEY to a stable, independent secret
before account creation. By default the application uses JWT_SECRET with a separate
derivation salt. Key changes require affected account holders to use email recovery.
Older accounts with only a password hash have no retrievable temporary password.

* GET /api/admin/{students|teachers}?search=&page=0 returns up to 20 account summaries and hasMore.
* GET /api/admin/{students|teachers}/{id} returns credentialId and temporaryPassword to admins only.
  An empty password means recovery is required if the account holder has forgotten it.
* POST /api/{student|teacher}/change-password takes a portal bearer token,
  currentPassword and newPassword (10 characters minimum, 72 UTF-8 bytes maximum).
* POST /api/{student|teacher}/forgot-password takes credentialId. A registered
  address receives an eight-digit code valid for ten minutes with five attempts.
  Requests for the same account are limited to one per minute.
* POST /api/{student|teacher}/reset-password takes credentialId, code and newPassword.
  Successful password updates invalidate old sessions and temporary credentials.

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

### Admin account management

Use an admin bearer token with either `/api/admin/students/{id}` or `/api/admin/teachers/{id}`.

- Append `/profile` for GET to read the profile and temporary password status without revealing credentials.
- PUT accepts the profile fields from account creation. Changing email invalidates sessions and reset codes. If `temporaryRevoked` is true, use Forgot password with the new email.
- DELETE permanently removes the portal account and returns HTTP 204. It leaves separate admission records intact.

### Classroom

Each student has one batch. Teacher profiles accept newline-separated batch names in `batches`. Use unique, case-sensitive names across courses and years. Reusing a batch gives its members access to the existing batch history. Admins can list student batches via GET `/api/classroom/batches`.

Student and teacher bearer tokens use GET `/api/classroom` for the current roster and visible activity. POST creates an item. PUT `/api/classroom/{id}` updates meetings, leave decisions or grades. DELETE cancels a meeting owned by the teacher. GET `/api/classroom/{id}/file` returns a scoped base64 PDF. Files are stored in MongoDB with a 3 MiB decoded limit. Check storage usage before large rollouts. PDF signature validation does not scan for malware.

Meetings use UTC instants. Daily attendance is one mark per student, batch and date. Removing a student also removes their private classroom items. Shared batch materials remain.
