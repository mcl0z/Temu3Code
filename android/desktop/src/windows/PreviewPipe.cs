// Forward only this process's standard pipes to Chromium. No listening socket,
// shell, browser extension, or access to a user's existing browser session.
using System;
using System.Diagnostics;
using System.Runtime.InteropServices;

internal static class PreviewPipe {
    [DllImport("kernel32.dll")] private static extern IntPtr GetStdHandle(int id);
    [DllImport("kernel32.dll")] private static extern bool SetHandleInformation(IntPtr handle, uint mask, uint flags);
    [DllImport("kernel32.dll")] private static extern uint GetFileType(IntPtr handle);

    private static long Pipe(int id) {
        IntPtr handle = GetStdHandle(id);
        if (GetFileType(handle) != 3 || !SetHandleInformation(handle, 1, 1))
            throw new InvalidOperationException("Expected inherited pipe");
        return handle.ToInt64();
    }

    internal static int Main(string[] args) {
        if (args.Length < 2) return 1;
        long read = Pipe(-10), write = Pipe(-11);
        var start = new ProcessStartInfo(args[0]) {
            UseShellExecute = false, CreateNoWindow = true,
            RedirectStandardInput = true, RedirectStandardOutput = true,
            Arguments = "--remote-debugging-io-pipes=" + read + "," + write
        };
        for (int i = 1; i < args.Length; ++i) {
            if (args[i].Contains("\"") || args[i].EndsWith("\\")) return 1;
            start.Arguments += " \"" + args[i] + "\"";
        }
        using (var child = Process.Start(start)) {
            child.StandardInput.Close();
            child.BeginOutputReadLine();
            child.WaitForExit();
            return child.ExitCode;
        }
    }
}
