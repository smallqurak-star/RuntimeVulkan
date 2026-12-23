using System.Security.Cryptography;

if (args.Length == 4 && args[0] == "--verify")
{
    using var verifier = RSA.Create();
    verifier.ImportFromPem(File.ReadAllText(args[1]));
    var manifest = File.ReadAllBytes(args[2]);
    var signature = File.ReadAllBytes(args[3]);
    return verifier.VerifyData(
        manifest,
        signature,
        HashAlgorithmName.SHA256,
        RSASignaturePadding.Pkcs1) ? 0 : 1;
}

if (args.Length != 2)
{
    Console.Error.WriteLine("usage: TestKeyGenerator <private-pem> <public-pem>");
    return 2;
}

using var rsa = RSA.Create(2048);
File.WriteAllText(args[0], rsa.ExportPkcs8PrivateKeyPem());
File.WriteAllText(args[1], rsa.ExportSubjectPublicKeyInfoPem());
return 0;
