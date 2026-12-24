// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using System.Text;

namespace Sukrara.Core;

/// <summary>Why a secret couldn't be read or kept (the Mac's <c>KeychainError</c>). Shown as a broken link ("Can't read
/// …"), never as "not following". Its message has only the code Windows gave: never the secret, nor whose it
/// is.</summary>
public sealed class SecretsError(int code) : Exception($"Windows refused a saved secret (0x{code:x8})")
{
    /// <summary>What Windows says of a damaged file, or another program's: ERROR_INVALID_DATA, and for one emptied or
    /// cut ERROR_INVALID_PARAMETER, also as an NTSTATUS.</summary>
    const int InvalidData = 13, InvalidParameter = 87, InvalidParameterStatus = unchecked((int)0xd000000d);
    /// <summary>NTE_BAD_KEY_STATE: the key that opens it belongs to another Windows account or PC, or its password was
    /// reset by force.</summary>
    public const int BadKeyState = unchecked((int)0x8009000b);

    /// <summary>What Windows said (GetLastError, or an HRESULT).</summary>
    public int Code { get; } = code;

    /// <summary>Windows will never open it again, so asking again by itself doesn't help: it waits for the person, who
    /// signs in (or pairs) again. The Mac's is their <i>Deny</i>, which Windows never asks for. Anything else (the
    /// protection service not up yet at sign-in, a file held by a virus scanner) is no refusal: it is read
    /// again.</summary>
    public static bool IsRefusal(Exception error) => error is SecretsError
    {
        Code: InvalidData or InvalidParameter or InvalidParameterStatus or BadKeyState,
    };
}

/// <summary>The secrets of one service (the Mac's <c>KeychainStore</c>): one file per account in a folder
/// (<c>SukraraPaths.Secrets</c>), encrypted by Windows (DPAPI) so that only this person's Windows account on this PC
/// opens it, with the service's name mixed in, so a dev run never opens the installed app's.</summary>
public sealed class SecretsStore(string directory, string service = SukraraIDs.SecretsService) : SecretStoring
{
    /// <summary>The account holding the follower state (<c>FollowerState</c> JSON).</summary>
    public const string FollowerAccount = "follower";

    readonly byte[] service = Encoding.UTF8.GetBytes(service);

    public byte[]? Read(string account)
    {
        var url = Url(account);
        return Files(() => StoreFiles.Read(url)) is { } stored ? Dpapi.Unprotect(stored, service) : null;
    }

    public void Write(byte[] data, string account)
    {
        var url = Url(account);
        var closed = Dpapi.Protect(data, service);
        Files(() =>
        {
            StoreFiles.Write(closed, url);
            return true;
        });
    }

    public void Delete(string account)
    {
        var url = Url(account);
        Files(() =>
        {
            StoreFiles.Remove(url);
            return true;
        });
    }

    /// <summary>The accounts are the app's own names: one that isn't a plain file name is a bug.</summary>
    string Url(string account) =>
        account.Length > 0 && account.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_' or '.')
            ? Path.Combine(directory, account + ".secret")
            : throw new ArgumentException("not an account's name", nameof(account));

    /// <summary>The disk's errors name the file and its folder: only their code goes on.</summary>
    static T Files<T>(Func<T> body)
    {
        try { return body(); }
        catch (Exception e) when (StoreFiles.IsRefusal(e)) { throw new SecretsError(e.HResult); }
    }

    /// <summary>Windows' data protection for the signed-in person (crypt32), never with a window of its own.</summary>
    static class Dpapi
    {
        const int UIForbidden = 1;

        [StructLayout(LayoutKind.Sequential)]
        struct Blob
        {
            public int Size;
            public nint Data;
        }

        delegate bool Call(in Blob from, in Blob mixed, out Blob to);

        public static byte[] Protect(byte[] data, byte[] entropy) => Run(
            data, entropy, (in from, in mixed, out to) => CryptProtectData(from, null, mixed, 0, 0, UIForbidden, out to));

        public static byte[] Unprotect(byte[] data, byte[] entropy) => Run(
            data, entropy, (in from, in mixed, out to) => CryptUnprotectData(from, 0, mixed, 0, 0, UIForbidden, out to));

        static byte[] Run(byte[] data, byte[] entropy, Call call)
        {
            var from = GCHandle.Alloc(data, GCHandleType.Pinned);
            var mixed = GCHandle.Alloc(entropy, GCHandleType.Pinned);
            Blob to = default;
            try
            {
                var done = call(
                    new Blob { Size = data.Length, Data = from.AddrOfPinnedObject() },
                    new Blob { Size = entropy.Length, Data = mixed.AddrOfPinnedObject() }, out to);
                if (!done) throw new SecretsError(Marshal.GetLastPInvokeError());
                var result = new byte[to.Size];
                Marshal.Copy(to.Data, result, 0, to.Size);
                return result;
            }
            finally
            {
                from.Free();
                mixed.Free();
                if (to.Data != 0)
                {
                    // Windows' copy may be the open secret: nothing of it stays in memory
                    Marshal.Copy(new byte[to.Size], 0, to.Data, to.Size);
                    LocalFree(to.Data);
                }
            }
        }

        [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
        [return: MarshalAs(UnmanagedType.Bool)]
        static extern bool CryptProtectData(
            in Blob from, string? description, in Blob entropy, nint reserved, nint prompt, int flags, out Blob to);

        [DllImport("crypt32.dll", SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        static extern bool CryptUnprotectData(
            in Blob from, nint description, in Blob entropy, nint reserved, nint prompt, int flags, out Blob to);

        [DllImport("kernel32.dll")]
        static extern nint LocalFree(nint memory);
    }
}

public static class SecretsPlace
{
    extension(SukraraPaths paths)
    {
        /// <summary>The keys and passwords (<see cref="SecretsStore"/>), encrypted.</summary>
        public string Secrets => Path.Combine(paths.Root, "Secrets");
    }
}
