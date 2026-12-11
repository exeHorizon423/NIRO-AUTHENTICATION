# The ViewModel is created reflectively with an Application argument.
-keep class com.niro.authentication.AppViewModel { <init>(android.app.Application); }

# Bouncy Castle is only used for Argon2id and scrypt.
-dontwarn org.bouncycastle.**
