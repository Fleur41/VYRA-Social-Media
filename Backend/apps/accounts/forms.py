from django import forms
from django.contrib.auth import password_validation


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


class WebPasswordResetForm(forms.Form):
    """A new password from a reset link opened in a browser."""

    uid = forms.CharField(widget=forms.HiddenInput)
    token = forms.CharField(widget=forms.HiddenInput)
    new_password = forms.CharField(
        label="New password", strip=False, widget=forms.PasswordInput(attrs={"autocomplete": "new-password"})
    )
    again = forms.CharField(
        label="New password again", strip=False, widget=forms.PasswordInput(attrs={"autocomplete": "new-password"})
    )

    def __init__(self, *args, user=None, **kwargs):
        super().__init__(*args, **kwargs)
        self.user = user

    def clean(self):
        data = super().clean()
        new, again = data.get("new_password"), data.get("again")
        if new and again and new != again:
            self.add_error("again", "The two passwords don't match.")
        elif new and self.user is not None:
            try:
                password_validation.validate_password(new, user=self.user)
            except forms.ValidationError as error:
                self.add_error("new_password", error)
        return data
