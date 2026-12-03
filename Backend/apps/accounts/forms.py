from django import forms


class WebAccountDeleteForm(forms.Form):
    """The web account-deletion form (Google Play's required deletion link)."""

    login = forms.CharField(
        label="Username or email",
        max_length=254,
        widget=forms.TextInput(attrs={"autocomplete": "username", "autocapitalize": "none", "spellcheck": "false"}),
    )
    password = forms.CharField(
        label="Password",
        strip=False,
        widget=forms.PasswordInput(attrs={"autocomplete": "current-password"}),
    )
    confirm = forms.BooleanField(
        label="I understand this permanently deletes my account and can't be undone.",
        error_messages={"required": "Tick the box to confirm."},
    )
