if (args.Length != 1)
{
    return 2;
}

File.WriteAllText(args[0], "CORECLR_NATIVE_MANAGED_OK");
return 0;
