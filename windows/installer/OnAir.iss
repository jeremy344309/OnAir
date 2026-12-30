; The installer of OnAir for Windows 10 and 11. For one user, without asking for an administrator.
; With Trial: the test app, which stands beside the real one: other names, other places, nothing under "Open with".
#ifdef Trial
  #define Name "OnAir TEST"
  #define Mark "OnAir.Test"
  #define Id "{{0D5C3C1E-5B7E-4C0B-8E39-7A1F2B9D6E52}"
  #define Out2 "OnAir-TEST-Setup"
#else
  #define Name "OnAir"
  #define Mark "OnAir.Player"
  #define Id "{{6B0E2B0B-6C2F-4A52-9C1B-0A1E5D7F3C41}"
  #define Out2 "OnAir-Setup"
#endif
#ifndef Version
  #define Version "0.0.0"
#endif
[Setup]
AppId={#Id}
AppName={#Name}
AppVersion={#Version}
AppVerName={#Name} {#Version}
AppPublisher=OnAir
AppPublisherURL=https://github.com/jeremy344309/OnAir
AppSupportURL=https://github.com/jeremy344309/OnAir
VersionInfoVersion={#Version}
DefaultDirName={localappdata}\Programs\{#Name}
DisableDirPage=auto
DisableProgramGroupPage=yes
DisableReadyPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir={#Out}
OutputBaseFilename={#Out2}
SetupIconFile=..\src\main\icons\onair.ico
UninstallDisplayIcon={app}\OnAir.exe
UninstallDisplayName={#Name}
Compression=lzma2/max
SolidCompression=yes
LZMANumBlockThreads=2
WizardStyle=modern dynamic
CloseApplications=yes
RestartApplications=no
ShowLanguageDialog=auto

[Languages]
Name: "en"; MessagesFile: "compiler:Default.isl"
Name: "he"; MessagesFile: "compiler:Languages\Hebrew.isl"

[CustomMessages]
en.Desktop=Put a shortcut on the desktop
he.Desktop=להוסיף קיצור דרך לשולחן העבודה
en.Open=Open {#Name}
he.Open=לפתוח את {#Name}
en.Running=OnAir is open. Please close it first (also beside the clock: right-click its icon there and choose Quit), then press OK.
he.Running=OnAir פתוח. יש לסגור אותו קודם (גם ליד השעון: לחיצה ימנית על הסמל שלו ואז יציאה), ואז ללחוץ על אישור.
en.Data=Also delete your favorites, TV lists and settings on this computer?%n%nNo (recommended): they are there again if you install OnAir later. Your music files are never touched.
he.Data=למחוק גם את המועדפים, רשימות הטלוויזיה וההגדרות מהמחשב הזה?%n%nלא (מומלץ): הם יחכו כאן אם תתקינו את OnAir שוב. קובצי המוזיקה שלכם לא נמחקים בשום מקרה.

[Tasks]
Name: "desktop"; Description: "{cm:Desktop}"; Flags: checkedonce

[InstallDelete]
; (Libraries of an older version would lie beside the new ones.)
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#Source}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{userprograms}\{#Name}"; Filename: "{app}\OnAir.exe"; AppUserModelID: "{#Mark}"
Name: "{userdesktop}\{#Name}"; Filename: "{app}\OnAir.exe"; AppUserModelID: "{#Mark}"; Tasks: desktop

[Registry]
#ifndef Trial
; OnAir is offered under "Open with" for music and channel lists; nothing that opens with another program now is changed.
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe"; ValueType: string; ValueName: "FriendlyAppName"; ValueData: "OnAir"; Flags: uninsdeletekey
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\shell\open\command"; ValueType: string; ValueData: """{app}\OnAir.exe"" ""%1"""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".mp3"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".flac"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".m4a"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".ogg"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".opus"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".wav"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".wma"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".m3u"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\Applications\OnAir.exe\SupportedTypes"; ValueType: string; ValueName: ".m3u8"; ValueData: ""
#endif
; (Set inside the app; goes with it.)
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "{#Name}"; Flags: uninsdeletevalue dontcreatekey

[Run]
Filename: "{app}\OnAir.exe"; Description: "{cm:Open}"; Flags: nowait postinstall skipifsilent
Filename: "{app}\OnAir.exe"; Flags: nowait; Check: OpensAgain

[UninstallDelete]
Type: files; Name: "{app}\app\start.jsa"
Type: filesandordirs; Name: "{localappdata}\{#Name}\cache"

[Code]
function OpenProcess(Access: DWORD; Inherit: BOOL; Pid: DWORD): THandle; external 'OpenProcess@kernel32.dll stdcall';
function WaitForSingleObject(H: THandle; Ms: DWORD): DWORD; external 'WaitForSingleObject@kernel32.dll stdcall';
function CloseHandle(H: THandle): BOOL; external 'CloseHandle@kernel32.dll stdcall';
{ An update that the app itself started: it is given time to close and to save everything. }
function InitializeSetup: Boolean;
var Pid: Integer; H: THandle;
begin
  Result := True;
  Pid := StrToIntDef(ExpandConstant('{param:waitpid|0}'), 0);
  if Pid > 0 then begin
    H := OpenProcess($100000, False, Pid);
    if H <> 0 then begin WaitForSingleObject(H, 30000); CloseHandle(H); end;
    Sleep(500);
  end;
end;
function InitializeUninstall: Boolean;
begin
  Result := True;
  while CheckForMutexes('{#Mark}.Running') do begin
    if UninstallSilent then exit;
    if MsgBox(CustomMessage('Running'), mbInformation, MB_OKCANCEL) <> IDOK then begin Result := False; exit; end;
  end;
end;
function OpensAgain: Boolean;
begin
  Result := WizardSilent and (ExpandConstant('{param:open|0}') = '1');
end;
procedure CurUninstallStepChanged(Step: TUninstallStep);
begin
  if (Step = usPostUninstall) and not UninstallSilent then
    if MsgBox(CustomMessage('Data'), mbConfirmation, MB_YESNO or MB_DEFBUTTON2) = IDYES then begin
      DelTree(ExpandConstant('{userappdata}\{#Name}'), True, True, True);
      { (What web channels stored: cookies and files of their pages.) }
      DelTree(ExpandConstant('{localappdata}\{#Name}\web'), True, True, True);
    end;
end;
{ TV channels that are web pages need Microsoft's WebView2, which Windows 11 has and nearly every Windows 10. Where it is missing it is fetched from
  Microsoft and installed for this user. Without internet the app is installed all the same, and says itself where to get it. }
function HasWebView: Boolean;
var V: String; K: String;
begin
  K := 'Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}';
  Result := (RegQueryStringValue(HKLM32, 'SOFTWARE\' + K, 'pv', V) or RegQueryStringValue(HKCU, 'Software\' + K, 'pv', V)) and (V <> '') and (V <> '0.0.0.0');
end;
procedure CurStepChanged(Step: TSetupStep);
var Code: Integer;
begin
  if (Step = ssPostInstall) and (not HasWebView and (ExpandConstant('{param:open|0}') <> '1') or (ExpandConstant('{param:webview|0}') = '1')) then
    try
      DownloadTemporaryFile('https://go.microsoft.com/fwlink/p/?LinkId=2124703', 'WebView2Setup.exe', '', nil);
      Exec(ExpandConstant('{tmp}\WebView2Setup.exe'), '/silent /install', '', SW_HIDE, ewWaitUntilTerminated, Code);
      Log('WebView2: ' + IntToStr(Code));
    except
      Log('WebView2: ' + GetExceptionMessage);
    end;
end;
