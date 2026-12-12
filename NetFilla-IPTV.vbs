Option Explicit

Dim fso, shell, scriptDir, nodeExe, localAppData, pf, pf86
Set fso = CreateObject("Scripting.FileSystemObject")
Set shell = CreateObject("WScript.Shell")

scriptDir = fso.GetParentFolderName(WScript.ScriptFullName)
localAppData = shell.ExpandEnvironmentStrings("%LOCALAPPDATA%")
pf = shell.ExpandEnvironmentStrings("%ProgramFiles%")
pf86 = shell.ExpandEnvironmentStrings("%ProgramFiles(x86)%")

Function ResolveNodeExecutable()
  Dim candidates, i, p, pathEnv, pathDirs, dir
  candidates = Array( _
    localAppData & "\pi-node\current\node.exe", _
    pf & "\nodejs\node.exe", _
    pf86 & "\nodejs\node.exe" _
  )

  For i = 0 To UBound(candidates)
    p = candidates(i)
    If p <> "" And fso.FileExists(p) Then
      ResolveNodeExecutable = p
      Exit Function
    End If
  Next

  pathEnv = shell.ExpandEnvironmentStrings("%PATH%")
  If pathEnv <> "" And pathEnv <> "%PATH%" Then
    pathDirs = Split(pathEnv, ";")
    For i = 0 To UBound(pathDirs)
      dir = Trim(pathDirs(i))
      If Left(dir, 1) = """" And Right(dir, 1) = """" And Len(dir) >= 2 Then
        dir = Mid(dir, 2, Len(dir) - 2)
      End If
      If dir <> "" Then
        If Right(dir, 1) = "\" Then
          p = dir & "node.exe"
        Else
          p = dir & "\node.exe"
        End If
        If fso.FileExists(p) Then
          ResolveNodeExecutable = p
          Exit Function
        End If
      End If
    Next
  End If

  ResolveNodeExecutable = ""
End Function

nodeExe = ResolveNodeExecutable()
If nodeExe = "" Then
  MsgBox "Node.js 20+ was not found on PATH or in standard folders." & vbCrLf & "Install Node.js or run start-player.bat for diagnostics.", vbCritical, "NetFilla IPTV"
  WScript.Quit 1
End If

shell.CurrentDirectory = scriptDir
shell.Run """" & nodeExe & """ """ & scriptDir & "\desktop-app.mjs""", 0, False
