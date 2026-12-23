using System.IO.Compression;
using System.Security.Cryptography;
using System.Text;
using System.Xml;
using System.Xml.Linq;

internal static class Program
{
    private const string RuntimeId = "dotnet-coreclr-android";
    private const string RuntimeVersion = "11.0.1";
    private const string CompilerId = "dotnet-sdk";
    private const string CompilerVersion = "11.0.101";
    private const string SourceCommit = "d203efbcc95e6e682202de9bfe890a1bfd20a3f9";
    private const int ScriptAbiVersion = 1;
    private const long MaximumSourceBytes = 256L * 1024 * 1024;

    private static readonly DateTimeOffset StableZipTimestamp = new(1980, 1, 1, 0, 0, 0, TimeSpan.Zero);
    private static readonly Dictionary<string, RuntimeSourcePin> SourcePins = new(StringComparer.Ordinal)
    {
        ["arm64-v8a"] = new(
            "Microsoft.NETCore.App.Runtime.android-arm64",
            "1dff3d2fe49fbcfc298399eaee44dd4e7c19a47bebcdcfd701831f2cc30f5a71"),
        ["x86_64"] = new(
            "Microsoft.NETCore.App.Runtime.android-x64",
            "9cc275d3d659073f4af39b4c5fa5c962acdeba751072913ac9b2b99d187bb201"),
    };

    public static int Main(string[] args)
    {
        try
        {
            if (args.Length == 1 && args[0] is "--help" or "-h")
            {
                PrintUsage();
                return 0;
            }

            var options = ParseOptions(args);
            BuildPackage(options);
            return 0;
        }
        catch (Exception error)
        {
            Console.Error.WriteLine($"Runtime package creation failed: {error.Message}");
            return 1;
        }
    }

    private static PackageOptions ParseOptions(string[] args)
    {
        var values = new Dictionary<string, string>(StringComparer.Ordinal);
        for (var index = 0; index < args.Length; index += 2)
        {
            if (index + 1 >= args.Length || !args[index].StartsWith("--", StringComparison.Ordinal))
            {
                throw new ArgumentException("Every option must have one value.");
            }

            var key = args[index];
            if (key is not ("--abi" or "--runtime-package" or "--private-key" or "--output" or "--public-key-out" or "--host-root") ||
                !values.TryAdd(key, args[index + 1]))
            {
                throw new ArgumentException($"Unknown or duplicate option: {key}");
            }
        }

        foreach (var required in new[] { "--abi", "--runtime-package", "--private-key", "--output" })
        {
            if (!values.ContainsKey(required)) throw new ArgumentException($"Required option is missing: {required}");
        }

        if (!SourcePins.ContainsKey(values["--abi"]))
        {
            throw new ArgumentException("ABI must be arm64-v8a or x86_64.");
        }

        return new PackageOptions(
            values["--abi"],
            Path.GetFullPath(values["--runtime-package"]),
            Path.GetFullPath(values["--private-key"]),
            Path.GetFullPath(values["--output"]),
            values.TryGetValue("--public-key-out", out var publicKeyPath) ? Path.GetFullPath(publicKeyPath) : null,
            values.TryGetValue("--host-root", out var hostRootPath) ? Path.GetFullPath(hostRootPath) : null);
    }

    private static void BuildPackage(PackageOptions options)
    {
        var pin = SourcePins[options.Abi];
        RequireRegularFile(options.RuntimePackagePath, "Runtime NuGet package");
        RequireRegularFile(options.PrivateKeyPath, "Signing private key");
        if (new FileInfo(options.RuntimePackagePath).Length is <= 0 or > MaximumSourceBytes)
        {
            throw new InvalidDataException("Runtime NuGet package size is outside the permitted range.");
        }

        if (PathEquals(options.RuntimePackagePath, options.OutputPath))
        {
            throw new InvalidOperationException("Output path cannot overwrite the source runtime package.");
        }
        if (options.PublicKeyOutputPath is not null &&
            (PathEquals(options.PublicKeyOutputPath, options.OutputPath) ||
             PathEquals(options.PublicKeyOutputPath, options.PrivateKeyPath) ||
             PathEquals(options.PublicKeyOutputPath, options.RuntimePackagePath)))
        {
            throw new InvalidOperationException("Public-key output must not overwrite the runtime package, signing key, or .rvpackage output.");
        }

        var sourceHash = HashFile(options.RuntimePackagePath);
        if (!string.Equals(sourceHash, pin.Sha256, StringComparison.Ordinal))
        {
            throw new InvalidDataException($"Pinned {options.Abi} runtime package SHA-256 mismatch: {sourceHash}");
        }

        byte[] licenseBytes;
        byte[] thirdPartyNoticeBytes;
        using (var source = ZipFile.OpenRead(options.RuntimePackagePath))
        {
            ValidateNuGetIdentity(source, pin);
            licenseBytes = ReadRequiredEntry(source, "LICENSE.TXT");
            thirdPartyNoticeBytes = ReadRequiredEntry(source, "THIRD-PARTY-NOTICES.TXT");
        }

        var licenseRecords = new[]
        {
            new PayloadRecord("licenses/LICENSE.TXT", licenseBytes.LongLength, HashBytes(licenseBytes)),
            new PayloadRecord("licenses/THIRD-PARTY-NOTICES.TXT", thirdPartyNoticeBytes.LongLength, HashBytes(thirdPartyNoticeBytes)),
        }.OrderBy(record => record.Path, StringComparer.Ordinal).ToArray();
        var artifactPath = $"runtime-packages/{options.Abi}/{pin.PackageId}.{RuntimeVersion}.nupkg";
        var hostFiles = options.HostRootPath is null
            ? Array.Empty<HostPayload>()
            : CollectHostPayloads(options.HostRootPath, options.Abi);
        var manifestBytes = EncodeManifest(
            options.Abi,
            artifactPath,
            new FileInfo(options.RuntimePackagePath).Length,
            sourceHash,
            licenseRecords,
            hostFiles);

        using var signer = RSA.Create();
        signer.ImportFromPem(File.ReadAllText(options.PrivateKeyPath));
        if (signer.KeySize < 2048) throw new CryptographicException("Package signing key must be RSA 2048-bit or stronger.");
        var signatureBytes = signer.SignData(manifestBytes, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);

        WritePackageAtomically(
            options.OutputPath,
            options.RuntimePackagePath,
            artifactPath,
            new FileInfo(options.RuntimePackagePath).Length,
            sourceHash,
            manifestBytes,
            signatureBytes,
            licenseBytes,
            thirdPartyNoticeBytes,
            hostFiles);
        if (options.PublicKeyOutputPath is not null)
        {
            WriteTextAtomically(options.PublicKeyOutputPath, signer.ExportSubjectPublicKeyInfoPem());
        }

        Console.WriteLine($"Package created: {options.OutputPath}");
        Console.WriteLine($"ABI: {options.Abi}; source SHA-256: {sourceHash}");
        Console.WriteLine($"Manifest SHA-256: {HashBytes(manifestBytes)}");
        Console.WriteLine($"Pinned public-key SHA-256: {HashBytes(signer.ExportSubjectPublicKeyInfo())}");
        Console.WriteLine($"Manifest format: {(hostFiles.Count == 0 ? "RVPKG-MANIFEST-1" : "RVPKG-MANIFEST-2")}");
        Console.WriteLine($"Host files: {hostFiles.Count}");
        Console.WriteLine("This package is signed, but it is not production-installable until this public key is pinned by the RuntimeVulkan APK.");
    }

    private static void ValidateNuGetIdentity(ZipArchive source, RuntimeSourcePin pin)
    {
        var nuspecs = source.Entries.Where(entry => entry.FullName.EndsWith(".nuspec", StringComparison.OrdinalIgnoreCase)).ToArray();
        if (nuspecs.Length != 1) throw new InvalidDataException("Runtime NuGet package must contain exactly one nuspec.");

        using var stream = nuspecs[0].Open();
        using var reader = XmlReader.Create(stream, new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null });
        var document = XDocument.Load(reader);
        string Element(string name) => document.Descendants().Single(element => element.Name.LocalName == name).Value;
        var repository = document.Descendants().Single(element => element.Name.LocalName == "repository");
        var commit = repository.Attribute("commit")?.Value;
        if (!string.Equals(Element("id"), pin.PackageId, StringComparison.OrdinalIgnoreCase) ||
            !string.Equals(Element("version"), RuntimeVersion, StringComparison.Ordinal) ||
            !string.Equals(commit, SourceCommit, StringComparison.Ordinal))
        {
            throw new InvalidDataException("NuGet package ID, version, or upstream source commit does not match the pinned runtime input.");
        }
    }

    private static byte[] ReadRequiredEntry(ZipArchive archive, string name)
    {
        var matches = archive.Entries.Where(entry => string.Equals(entry.FullName, name, StringComparison.Ordinal)).ToArray();
        if (matches.Length != 1 || matches[0].Length is <= 0 or > 4 * 1024 * 1024)
        {
            throw new InvalidDataException($"Runtime NuGet package must contain exactly one non-empty {name} entry under 4 MiB.");
        }

        using var stream = matches[0].Open();
        using var memory = new MemoryStream(checked((int)matches[0].Length));
        stream.CopyTo(memory);
        if (memory.Length != matches[0].Length) throw new InvalidDataException($"Unable to read the complete {name} entry.");
        return memory.ToArray();
    }

    private static byte[] EncodeManifest(
        string abi,
        string artifactPath,
        long artifactSize,
        string artifactHash,
        IReadOnlyList<PayloadRecord> notices,
        IReadOnlyList<HostPayload> hostFiles)
    {
        var lines = new List<string>
        {
            hostFiles.Count == 0 ? "RVPKG-MANIFEST-1" : "RVPKG-MANIFEST-2",
            "packageAbiVersion=1",
            $"scriptAbiVersion={ScriptAbiVersion}",
            $"runtimeId={RuntimeId}",
            $"runtimeVersion={RuntimeVersion}",
            $"compilerId={CompilerId}",
            $"compilerVersion={CompilerVersion}",
            $"abi={abi}",
            $"artifact={artifactPath}|{artifactSize}|{artifactHash}",
        };
        if (hostFiles.Count > 0)
        {
            lines.Add("hostLayout=android-coreclr-v1");
            lines.AddRange(hostFiles.OrderBy(file => file.Path, StringComparer.Ordinal)
                .Select(file => $"hostFile={file.Role}|{file.Path}|{file.Size}|{file.Sha256}"));
        }
        lines.AddRange(notices.Select(notice => $"license={notice.Path}|{notice.Size}|{notice.Sha256}"));
        return Encoding.UTF8.GetBytes(string.Join('\n', lines) + "\n");
    }

    private static void WritePackageAtomically(
        string outputPath,
        string sourcePath,
        string artifactPath,
        long expectedArtifactSize,
        string expectedArtifactHash,
        byte[] manifest,
        byte[] signature,
        byte[] license,
        byte[] thirdPartyNotices,
        IReadOnlyList<HostPayload> hostFiles)
    {
        var outputDirectory = Path.GetDirectoryName(outputPath) ?? throw new InvalidOperationException("Output directory is missing.");
        Directory.CreateDirectory(outputDirectory);
        var temporaryPath = Path.Combine(outputDirectory, $".{Path.GetFileName(outputPath)}.tmp-{Guid.NewGuid():N}");
        try
        {
            using (var output = new FileStream(temporaryPath, FileMode.CreateNew, FileAccess.ReadWrite, FileShare.None))
            using (var archive = new ZipArchive(output, ZipArchiveMode.Create, leaveOpen: true))
            {
                WriteBytes(archive, "META-INF/runtime-package.manifest", manifest);
                WriteBytes(archive, "META-INF/runtime-package.sig", signature);
                WriteFile(archive, artifactPath, sourcePath, expectedArtifactSize, expectedArtifactHash);
                foreach (var hostFile in hostFiles.OrderBy(file => file.Path, StringComparer.Ordinal))
                {
                    WriteFile(archive, hostFile.Path, hostFile.SourcePath, hostFile.Size, hostFile.Sha256);
                }
                WriteBytes(archive, "licenses/LICENSE.TXT", license);
                WriteBytes(archive, "licenses/THIRD-PARTY-NOTICES.TXT", thirdPartyNotices);
                archive.Dispose();
                output.Flush(flushToDisk: true);
            }

            File.Move(temporaryPath, outputPath, overwrite: true);
        }
        finally
        {
            if (File.Exists(temporaryPath)) File.Delete(temporaryPath);
        }
    }

    private static void WriteBytes(ZipArchive archive, string path, byte[] bytes)
    {
        var entry = CreateEntry(archive, path);
        using var stream = entry.Open();
        stream.Write(bytes);
    }

    private static void WriteFile(ZipArchive archive, string path, string sourcePath, long expectedSize, string expectedHash)
    {
        var entry = CreateEntry(archive, path);
        using var input = new FileStream(sourcePath, FileMode.Open, FileAccess.Read, FileShare.Read);
        using var output = entry.Open();
        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        var buffer = new byte[128 * 1024];
        long total = 0;
        while (true)
        {
            var read = input.Read(buffer, 0, buffer.Length);
            if (read == 0) break;
            total += read;
            if (total > expectedSize) throw new IOException("Runtime package input changed while it was being copied.");
            hash.AppendData(buffer, 0, read);
            output.Write(buffer, 0, read);
        }

        if (total != expectedSize || !string.Equals(Convert.ToHexStringLower(hash.GetHashAndReset()), expectedHash, StringComparison.Ordinal))
        {
            throw new IOException("Runtime package input changed while it was being copied.");
        }
    }

    private static ZipArchiveEntry CreateEntry(ZipArchive archive, string path)
    {
        var entry = archive.CreateEntry(path, CompressionLevel.NoCompression);
        entry.LastWriteTime = StableZipTimestamp;
        entry.ExternalAttributes = 0;
        return entry;
    }

    private static void WriteTextAtomically(string path, string value)
    {
        var directory = Path.GetDirectoryName(path) ?? throw new InvalidOperationException("Public-key output directory is missing.");
        Directory.CreateDirectory(directory);
        var temporary = Path.Combine(directory, $".{Path.GetFileName(path)}.tmp-{Guid.NewGuid():N}");
        try
        {
            File.WriteAllText(temporary, value, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
            File.Move(temporary, path, overwrite: true);
        }
        finally
        {
            if (File.Exists(temporary)) File.Delete(temporary);
        }
    }

    private static void RequireRegularFile(string path, string label)
    {
        if (!File.Exists(path) || (File.GetAttributes(path) & FileAttributes.ReparsePoint) != 0)
        {
            throw new FileNotFoundException($"{label} is missing or is a reparse point.", path);
        }
    }

    private static string HashFile(string path)
    {
        using var stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read);
        return Convert.ToHexStringLower(SHA256.HashData(stream));
    }

    private static string HashBytes(ReadOnlySpan<byte> bytes) => Convert.ToHexStringLower(SHA256.HashData(bytes));

    private static IReadOnlyList<HostPayload> CollectHostPayloads(string hostRootPath, string abi)
    {
        RequireDirectoryTree(hostRootPath, "Host runtime root");
        var nativeRoot = Path.Combine(hostRootPath, "native");
        var frameworkRoot = Path.Combine(hostRootPath, "framework");
        if (!Directory.Exists(nativeRoot) || !Directory.Exists(frameworkRoot))
        {
            throw new DirectoryNotFoundException("Host runtime root must contain native and framework directories.");
        }

        var payloads = new List<HostPayload>();
        var nativeFiles = EnumerateFiles(nativeRoot)
            .Where(path => string.Equals(Path.GetExtension(path), ".so", StringComparison.OrdinalIgnoreCase))
            .ToArray();
        var frameworkFiles = EnumerateFiles(frameworkRoot)
            .Where(path => Path.GetExtension(path) is ".dll" or ".json")
            .ToArray();
        var requiredNativeNames = new[]
        {
            "libcoreclr.so",
            "libclrjit.so",
            "libSystem.Native.so",
            "libSystem.Globalization.Native.so",
            "libSystem.IO.Compression.Native.so",
            "libSystem.Security.Cryptography.Native.Android.so",
        };
        foreach (var required in requiredNativeNames)
        {
            if (!File.Exists(Path.Combine(nativeRoot, required)))
            {
                throw new FileNotFoundException($"Host runtime native file is missing: {required}");
            }
        }

        var coreLibSource = Path.Combine(frameworkRoot, "System.Private.CoreLib.dll");
        RequireRegularFile(coreLibSource, "Host System.Private.CoreLib.dll");
        payloads.Add(CreateHostPayload("CORELIB", coreLibSource, $"runtime-host/{abi}/native/System.Private.CoreLib.dll"));

        foreach (var source in nativeFiles)
        {
            var relative = Path.GetRelativePath(nativeRoot, source).Replace('\\', '/');
            var role = string.Equals(Path.GetFileName(source), "libcoreclr.so", StringComparison.Ordinal)
                ? "CORECLR"
                : "NATIVE_DEPENDENCY";
            payloads.Add(CreateHostPayload(role, source, $"runtime-host/{abi}/native/{relative}"));
        }

        var emittedFrameworkFiles = frameworkFiles
            .Where(source => !string.Equals(Path.GetFullPath(source), Path.GetFullPath(coreLibSource), StringComparison.OrdinalIgnoreCase));
        foreach (var source in emittedFrameworkFiles)
        {
            var relative = Path.GetRelativePath(frameworkRoot, source).Replace('\\', '/');
            payloads.Add(CreateHostPayload("FRAMEWORK", source, $"runtime-host/{abi}/framework/{relative}"));
        }

        var bridgeRoot = Path.Combine(hostRootPath, "bridge");
        if (Directory.Exists(bridgeRoot))
        {
            foreach (var source in EnumerateFiles(bridgeRoot))
            {
                var relative = Path.GetRelativePath(bridgeRoot, source).Replace('\\', '/');
                payloads.Add(CreateHostPayload("ANDROID_BRIDGE", source, $"runtime-host/{abi}/bridge/{relative}"));
            }
        }

        var duplicatePath = payloads.GroupBy(file => file.Path, StringComparer.Ordinal)
            .FirstOrDefault(group => group.Count() > 1);
        if (duplicatePath is not null) throw new InvalidDataException($"Host runtime output path is duplicated: {duplicatePath.Key}");
        return payloads.OrderBy(file => file.Path, StringComparer.Ordinal).ToArray();
    }

    private static HostPayload CreateHostPayload(string role, string sourcePath, string outputPath)
    {
        if (outputPath.StartsWith('/') || outputPath.Contains('\\') || outputPath.Contains(':') ||
            outputPath.Split('/').Any(segment => segment is "" or "." or ".."))
        {
            throw new InvalidDataException($"Host runtime output path is unsafe: {outputPath}");
        }
        var info = new FileInfo(sourcePath);
        if (info.Length <= 0) throw new InvalidDataException($"Host runtime file is empty: {sourcePath}");
        return new HostPayload(role, outputPath, Path.GetFullPath(sourcePath), info.Length, HashFile(sourcePath));
    }

    private static IReadOnlyList<string> EnumerateFiles(string root)
    {
        RequireDirectoryTree(root, "Host runtime directory");
        return Directory.EnumerateFiles(root, "*", SearchOption.AllDirectories)
            .OrderBy(path => Path.GetRelativePath(root, path), StringComparer.OrdinalIgnoreCase)
            .ToArray();
    }

    private static void RequireDirectoryTree(string root, string label)
    {
        if (!Directory.Exists(root) || (File.GetAttributes(root) & FileAttributes.ReparsePoint) != 0)
        {
            throw new DirectoryNotFoundException($"{label} is missing or is a reparse point: {root}");
        }
        foreach (var directory in Directory.EnumerateDirectories(root, "*", SearchOption.AllDirectories))
        {
            if ((File.GetAttributes(directory) & FileAttributes.ReparsePoint) != 0)
            {
                throw new IOException($"{label} contains a reparse-point directory: {directory}");
            }
        }
        foreach (var file in Directory.EnumerateFiles(root, "*", SearchOption.AllDirectories))
        {
            if ((File.GetAttributes(file) & FileAttributes.ReparsePoint) != 0)
            {
                throw new IOException($"{label} contains a reparse-point file: {file}");
            }
        }
    }

    private static bool PathEquals(string left, string right) =>
        string.Equals(Path.GetFullPath(left), Path.GetFullPath(right), OperatingSystem.IsWindows() ? StringComparison.OrdinalIgnoreCase : StringComparison.Ordinal);

    private static void PrintUsage() => Console.WriteLine(
        "Usage: RuntimePackageProducer --abi arm64-v8a|x86_64 --runtime-package <pinned .nupkg> --private-key <RSA PKCS#8 PEM> --output <.rvpackage> [--host-root <native/framework[/bridge] root>] [--public-key-out <PEM>]");

    private sealed record PackageOptions(string Abi, string RuntimePackagePath, string PrivateKeyPath, string OutputPath, string? PublicKeyOutputPath, string? HostRootPath);
    private sealed record PayloadRecord(string Path, long Size, string Sha256);
    private sealed record HostPayload(string Role, string Path, string SourcePath, long Size, string Sha256);
    private sealed record RuntimeSourcePin(string PackageId, string Sha256);
}
