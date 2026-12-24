# DriveDeck ProGuard / R8 Rules
# Keep custom views referenced from XML layouts
-keep public class com.drivedeck.ui.views.** extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Keep MapLibre MapView constructor referenced from XML
-keep public class org.maplibre.android.maps.MapView {
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Strip verbose debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
