internal static class Program
{
    private static int Main(string[] args)
    {
        if (args.Length != 1)
        {
            return 2;
        }

        File.WriteAllText(
            Path.Combine(AppContext.BaseDirectory, "ManagedEntry.started.txt"),
            "managed entry started");
        var status = RoslynWorkerProbe.CompileFixture();
        if (status == 0)
        {
            File.WriteAllText(args[0], "CORECLR_NATIVE_MANAGED_OK");
        }
        return status;
    }
}

internal static class RoslynWorkerProbe
{
    internal static int CompileFixture()
    {
        var resultPath = Path.Combine(AppContext.BaseDirectory, "RoslynWorkerProbe.result.txt");
        var outputPath = Path.Combine(AppContext.BaseDirectory, "RoslynWorkerProbe.dll");
        File.WriteAllText(resultPath, "ROSLYN_REFLECTION_HELPER_ENTERED");
        try
        {
            var baseDirectory = AppContext.BaseDirectory;
            var codeAnalysis = System.Runtime.Loader.AssemblyLoadContext.Default.LoadFromAssemblyPath(
                Path.Combine(baseDirectory, "Microsoft.CodeAnalysis.dll"));
            Append(resultPath, "CODE_ANALYSIS_LOADED");
            var csharp = System.Runtime.Loader.AssemblyLoadContext.Default.LoadFromAssemblyPath(
                Path.Combine(baseDirectory, "Microsoft.CodeAnalysis.CSharp.dll"));
            Append(resultPath, "CODE_ANALYSIS_CSHARP_LOADED");

            var syntaxTreeType = csharp.GetType("Microsoft.CodeAnalysis.CSharp.CSharpSyntaxTree", true)!;
            var parseText = syntaxTreeType.GetMethods(System.Reflection.BindingFlags.Public | System.Reflection.BindingFlags.Static)
                .Where(method => method.Name == "ParseText" && method.GetParameters().FirstOrDefault()?.ParameterType == typeof(string))
                .OrderBy(method => method.GetParameters().Length)
                .First();
            var syntaxTree = InvokeWithOptionalDefaults(parseText, new object?[]
            {
                "namespace RuntimeVulkanProbe { public sealed class CompileFixture { public int Answer => 42; } }",
            });
            Append(resultPath, "SYNTAX_PARSED");

            var codeAnalysisNamespace = "Microsoft.CodeAnalysis";
            var outputKindType = codeAnalysis.GetType(codeAnalysisNamespace + ".OutputKind", true)!;
            var outputKind = Enum.Parse(outputKindType, "DynamicallyLinkedLibrary");
            var optionsType = csharp.GetType("Microsoft.CodeAnalysis.CSharp.CSharpCompilationOptions", true)!;
            var optionsConstructor = optionsType.GetConstructors()
                .Where(constructor => constructor.GetParameters().FirstOrDefault()?.ParameterType == outputKindType)
                .OrderBy(constructor => constructor.GetParameters().Length)
                .First();
            var options = InvokeConstructorWithOptionalDefaults(optionsConstructor, new[] { outputKind });

            var metadataReferenceType = codeAnalysis.GetType(codeAnalysisNamespace + ".MetadataReference", true)!;
            var createReference = metadataReferenceType.GetMethods(System.Reflection.BindingFlags.Public | System.Reflection.BindingFlags.Static)
                .Where(method => method.Name == "CreateFromFile" && method.GetParameters().FirstOrDefault()?.ParameterType == typeof(string))
                .OrderBy(method => method.GetParameters().Length)
                .First();
            var trustedAssemblies = AppContext.GetData("TRUSTED_PLATFORM_ASSEMBLIES") as string
                ?? throw new InvalidOperationException("No trusted platform assembly list was provided.");
            var references = new List<object>();
            foreach (var path in trustedAssemblies.Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries))
            {
                var name = Path.GetFileName(path);
                if (name is "System.Private.CoreLib.dll" or "System.Runtime.dll")
                {
                    references.Add(InvokeWithOptionalDefaults(createReference, new object?[] { path })!);
                }
            }
            if (references.Count != 2) throw new InvalidOperationException("Pinned framework references were not found.");
            Append(resultPath, "FRAMEWORK_REFERENCES_CREATED");

            var compilationType = csharp.GetType("Microsoft.CodeAnalysis.CSharp.CSharpCompilation", true)!;
            var createCompilation = compilationType.GetMethods(System.Reflection.BindingFlags.Public | System.Reflection.BindingFlags.Static)
                .Where(method => method.Name == "Create" && method.GetParameters().FirstOrDefault()?.ParameterType == typeof(string))
                .OrderBy(method => method.GetParameters().Length)
                .First();
            var syntaxTrees = Array.CreateInstance(syntaxTree!.GetType(), 1);
            syntaxTrees.SetValue(syntaxTree, 0);
            var metadataReferences = Array.CreateInstance(metadataReferenceType, references.Count);
            for (var index = 0; index < references.Count; index++) metadataReferences.SetValue(references[index], index);
            var compilation = InvokeWithOptionalDefaults(createCompilation, new object?[]
            {
                "RuntimeVulkan.RoslynWorkerFixture",
                syntaxTrees,
                metadataReferences,
                options,
            });
            Append(resultPath, "COMPILATION_CREATED");

            using var assemblyBytes = new MemoryStream();
            var emitMethod = compilationType.GetMethods()
                .Where(method => method.Name == "Emit" && method.GetParameters().FirstOrDefault()?.ParameterType == typeof(Stream))
                .OrderBy(method => method.GetParameters().Length)
                .First();
            Append(resultPath, "EMIT_STARTED");
            var emit = InvokeWithOptionalDefaults(emitMethod, new object?[] { assemblyBytes }, compilation);
            Append(resultPath, "EMIT_FINISHED");
            var success = (bool)emit!.GetType().GetProperty("Success")!.GetValue(emit)!;
            if (!success)
            {
                File.AppendAllText(resultPath, Environment.NewLine + "ROSLYN_COMPILE_FAILED");
                return 22;
            }

            var image = assemblyBytes.ToArray();
            File.WriteAllBytes(outputPath, image);
            var hash = Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(image)).ToLowerInvariant();
            File.AppendAllText(resultPath,
                Environment.NewLine + "ROSLYN_COMPILE_OK" + Environment.NewLine +
                $"ROSLYN_OUTPUT_BYTES={image.Length}" + Environment.NewLine +
                $"ROSLYN_OUTPUT_SHA256={hash}" + Environment.NewLine +
                "ASSEMBLY_LOAD_NOT_RUN");
            return 0;
        }
        catch (Exception error)
        {
            var cause = error is System.Reflection.TargetInvocationException { InnerException: not null } invocation
                ? invocation.InnerException!
                : error;
            File.AppendAllText(
                resultPath,
                Environment.NewLine +
                $"ROSLYN_PROBE_FAILED: {cause.GetType().Name} 0x{cause.HResult:x8}: {cause.Message}");
            return 24;
        }
    }

    private static void Append(string path, string value) =>
        File.AppendAllText(path, Environment.NewLine + value);

    private static object? InvokeWithOptionalDefaults(
        System.Reflection.MethodInfo method,
        object?[] leadingArguments,
        object? target = null)
    {
        var parameters = method.GetParameters();
        var arguments = CreateArguments(parameters, leadingArguments);
        return method.Invoke(target, arguments);
    }

    private static object? InvokeConstructorWithOptionalDefaults(
        System.Reflection.ConstructorInfo constructor,
        object?[] leadingArguments) =>
        constructor.Invoke(CreateArguments(constructor.GetParameters(), leadingArguments));

    private static object?[] CreateArguments(
        System.Reflection.ParameterInfo[] parameters,
        object?[] leadingArguments)
    {
        if (leadingArguments.Length > parameters.Length)
            throw new ArgumentException("Too many reflection arguments.", nameof(leadingArguments));
        var arguments = new object?[parameters.Length];
        Array.Copy(leadingArguments, arguments, leadingArguments.Length);
        for (var index = leadingArguments.Length; index < parameters.Length; index++)
        {
            var parameter = parameters[index];
            arguments[index] = parameter.HasDefaultValue
                ? parameter.DefaultValue
                : parameter.ParameterType.IsValueType
                    ? Activator.CreateInstance(parameter.ParameterType)
                    : null;
        }
        return arguments;
    }
}
