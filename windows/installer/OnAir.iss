; The installer of OnAir for Windows 10 and 11. For one user, without asking for an administrator.
#ifndef Version
  #define Version "0.0.0"
#endif
[Setup]
AppId={{6B0E2B0B-6C2F-4A52-9C1B-0A1E5D7F3C41}
AppName=OnAir
AppVersion={#Version}
AppVerName=OnAir {#Version}
AppPublisher=OnAir
AppPublisherURL=https://github.com/jeremy344309/OnAir
AppSupportURL=https://github.com/jeremy344309/OnAir
VersionInfoVersion={#Version}
DefaultDirName={localappdata}\Programs\OnAir
DisableDirPage=auto
DisableProgramGroupPage=yes
DisableReadyPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir={#Out}
OutputBaseFilename=OnAir-Setup
SetupIconFile=..\src\main\icons\onair.ico
UninstallDisplayIcon={app}\OnAir.exe
UninstallDisplayName=OnAir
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
en.Open=Open OnAir
he.Open=לפתוח את OnAir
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
Name: "{userprograms}\OnAir"; Filename: "{app}\OnAir.exe"; AppUserModelID: "OnAir.Player"
Name: "{userdesktop}\OnAir"; Filename: "{app}\OnAir.exe"; AppUserModelID: "OnAir.Player"; Tasks: desktop

[Registry]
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
; (Set inside the app; goes with it.)
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "OnAir"; Flags: uninsdeletevalue dontcreatekey

[Run]
Filename: "{app}\OnAir.exe"; Description: "{cm:Open}"; Flags: nowait postinstall skipifsilent
Filename: "{app}\OnAir.exe"; Flags: nowait; Check: OpensAgain

[UninstallDelete]
Type: files; Name: "{app}\app\start.jsa"
Type: filesandordirs; Name: "{localappdata}\OnAir\cache"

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
  while CheckForMutexes('OnAir.Player.Running') do begin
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
      DelTree(ExpandConstant('{userappdata}\OnAir'), True, True, True);
      { (What web channels stored: cookies and files of their pages.) }
      DelTree(ExpandConstant('{localappdata}\OnAir\web'), True, True, True);
    end;
end;
