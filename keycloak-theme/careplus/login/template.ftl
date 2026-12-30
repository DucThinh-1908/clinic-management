<#-- Bố cục chung cho mọi trang của Keycloak (đăng nhập, quên mật khẩu, đổi mật khẩu, mã 2 lớp, báo lỗi...).
     Giữ nguyên các tham số và phần logic của template gốc Keycloak 24, chỉ thay khung giao diện theo trang đăng nhập CarePlus. -->
<#macro registrationLayout bodyClass="" displayInfo=false displayMessage=true displayRequiredFields=false eyebrow="">
<!DOCTYPE html>
<html class="${properties.kcHtmlClass!}"<#if realm.internationalizationEnabled> lang="${locale.currentLanguageTag}"</#if>>

<head>
    <meta charset="utf-8">
    <meta http-equiv="Content-Type" content="text/html; charset=UTF-8" />
    <meta name="robots" content="noindex, nofollow">

    <#if properties.meta?has_content>
        <#list properties.meta?split(' ') as meta>
            <meta name="${meta?split('==')[0]}" content="${meta?split('==')[1]}"/>
        </#list>
    </#if>
    <title>${msg("loginTitle",(realm.displayName!''))}</title>
    <link rel="icon" type="image/svg+xml" href="${url.resourcesPath}/img/favicon.svg" />
    <#if properties.stylesCommon?has_content>
        <#list properties.stylesCommon?split(' ') as style>
            <link href="${url.resourcesCommonPath}/${style}" rel="stylesheet" />
        </#list>
    </#if>
    <#if properties.styles?has_content>
        <#list properties.styles?split(' ') as style>
            <link href="${url.resourcesPath}/${style}" rel="stylesheet" />
        </#list>
    </#if>
    <#if properties.scripts?has_content>
        <#list properties.scripts?split(' ') as script>
            <script src="${url.resourcesPath}/${script}" type="text/javascript"></script>
        </#list>
    </#if>
    <script src="${url.resourcesPath}/js/menu-button-links.js" type="module"></script>
    <#if scripts??>
        <#list scripts as script>
            <script src="${script}" type="text/javascript"></script>
        </#list>
    </#if>
    <#if authenticationSession??>
        <script type="module">
            import { checkCookiesAndSetTimer } from "${url.resourcesPath}/js/authChecker.js";

            checkCookiesAndSetTimer(
              "${authenticationSession.authSessionId}",
              "${authenticationSession.tabId}",
              "${url.ssoLoginInOtherTabsUrl?no_esc}"
            );
        </script>
    </#if>
</head>

<body class="${properties.kcBodyClass!} ${bodyClass}">
<div class="cp-page">
  <div class="cp-shell">

    <nav class="cp-nav">
        <a class="cp-nav-link" href="#" onclick="history.back();return false;">
            <span class="cp-nav-circle">
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m12 19-7-7 7-7"/><path d="M19 12H5"/></svg>
            </span>
            ${msg("careplusBack")}
        </a>
        <#if client?? && client.baseUrl?has_content>
            <a class="cp-nav-link" href="${client.baseUrl}">
                ${msg("careplusHome")}
                <span class="cp-nav-circle">
                    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8"/><path d="M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></svg>
                </span>
            </a>
        </#if>
    </nav>

    <header class="cp-header">
        <div class="cp-eyebrow"><#if eyebrow?has_content>${eyebrow}<#else>${msg("careplusBrand")}</#if></div>

        <#if realm.internationalizationEnabled && locale.supported?size gt 1>
            <div class="cp-locale" id="kc-locale">
                <div id="kc-locale-dropdown" class="menu-button-links">
                    <button tabindex="1" id="kc-current-locale-link" aria-label="${msg("languages")}" aria-haspopup="true" aria-expanded="false" aria-controls="language-switch1">${locale.current}</button>
                    <ul role="menu" tabindex="-1" aria-labelledby="kc-current-locale-link" aria-activedescendant="" id="language-switch1">
                        <#assign i = 1>
                        <#list locale.supported as l>
                            <li role="none">
                                <a role="menuitem" id="language-${i}" href="${l.url}">${l.label}</a>
                            </li>
                            <#assign i++>
                        </#list>
                    </ul>
                </div>
            </div>
        </#if>

        <#if !(auth?has_content && auth.showUsername() && !auth.showResetCredentials())>
            <h1 id="kc-page-title"><#nested "header"></h1>
            <#if displayRequiredFields>
                <p class="cp-required-note"><span class="required">*</span> ${msg("requiredFields")}</p>
            </#if>
        <#else>
            <#nested "show-username">
            <div id="kc-username">
                <label id="kc-attempted-username">${auth.attemptedUsername}</label>
                <a id="reset-login" href="${url.loginRestartFlowUrl}" aria-label="${msg("restartLoginTooltip")}">${msg("restartLoginTooltip")}</a>
            </div>
            <#if displayRequiredFields>
                <p class="cp-required-note"><span class="required">*</span> ${msg("requiredFields")}</p>
            </#if>
        </#if>
    </header>

    <div id="kc-content">
      <div id="kc-content-wrapper">

        <#-- Hành động do ứng dụng yêu cầu thì không hiện cảnh báo "cần hoàn tất thao tác" -->
        <#if displayMessage && message?has_content && (message.type != 'warning' || !isAppInitiatedAction??)>
            <div class="cp-alert cp-alert-${message.type}">
                <span class="kc-feedback-text">${kcSanitize(message.summary)?no_esc}</span>
            </div>
        </#if>

        <#nested "form">

        <#if auth?has_content && auth.showTryAnotherWayLink()>
            <form id="kc-select-try-another-way-form" action="${url.loginAction}" method="post">
                <div class="${properties.kcFormGroupClass!}">
                    <input type="hidden" name="tryAnotherWay" value="on"/>
                    <a href="#" id="try-another-way"
                       onclick="document.forms['kc-select-try-another-way-form'].submit();return false;">${msg("doTryAnotherWay")}</a>
                </div>
            </form>
        </#if>

        <#nested "socialProviders">

        <#if displayInfo>
            <div id="kc-info">
                <div id="kc-info-wrapper">
                    <#nested "info">
                </div>
            </div>
        </#if>
      </div>
    </div>

  </div>
</div>
</body>
</html>
</#macro>
