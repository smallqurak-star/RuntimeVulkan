using Android.App;
using Android.OS;
using Android.Widget;

namespace RuntimeVulkan.RuntimeSmoke;

[Activity(Label = "RuntimeVulkan CoreCLR Smoke", MainLauncher = true, Exported = true)]
public sealed class MainActivity : Activity
{
    protected override void OnCreate(Bundle? savedInstanceState)
    {
        base.OnCreate(savedInstanceState);
        var status = new TextView(this)
        {
            Text = "CoreCLR Android package smoke",
            TextSize = 20,
        };
        status.SetTextColor(Android.Graphics.Color.Black);
        status.Gravity = Android.Views.GravityFlags.Center;
        SetContentView(status);
    }
}
