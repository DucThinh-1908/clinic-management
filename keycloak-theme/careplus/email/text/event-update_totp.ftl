<#ftl output_format="plainText">
<#setting time_zone="Asia/Ho_Chi_Minh">
${msg("eventUpdateTotpBody", event.date?datetime?string("HH:mm 'ngày' dd/MM/yyyy"), event.ipAddress)}
