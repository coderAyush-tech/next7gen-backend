function doPost(event) {
  const reply = (student, admin) => ContentService
    .createTextOutput(JSON.stringify({ student, admin }))
    .setMimeType(ContentService.MimeType.JSON);
  const secret = PropertiesService.getScriptProperties().getProperty('MAIL_SCRIPT_SECRET');
  const data = JSON.parse(event.postData.contents);
  if (!secret || secret.length < 32 || data.secret !== secret) return reply(false, false);

  function send(to, subject, body) {
    if (!/^[^@,;\s<>]+@[^@,;\s<>]+$/.test(to) || !body) return false;
    try {
      MailApp.sendEmail({ to, subject, body, name: 'Next7Gen Institute' });
      return true;
    } catch (error) {
      return false;
    }
  }

  if (data.portal === 'Student' || data.portal === 'Teacher') {
    return reply(send(data.student, 'Next7Gen ' + data.portal + ' login details', data.confirmation), true);
  }
  const student = send(data.student, data.admin ? 'Application Received - Next7Gen Institute' : 'Next7Gen password reset code', data.confirmation);
  const admin = !data.admin || send(data.admin, 'New Admission Application - Next7Gen Institute', data.notification);
  return reply(student, admin);
}
