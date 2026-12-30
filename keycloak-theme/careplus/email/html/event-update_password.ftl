<#-- Giờ Việt Nam thay vì giờ GMT của máy chủ -->
<#setting time_zone="Asia/Ho_Chi_Minh">
<#import "template.ftl" as layout>
<@layout.emailLayout>
${kcSanitize(msg("eventUpdatePasswordBodyHtml", event.date?datetime?string("HH:mm 'ngày' dd/MM/yyyy"), event.ipAddress))?no_esc}
</@layout.emailLayout>
