# Security Policy

Thanks for helping keep Brokoli JVM and its users safe. This page explains which
versions are supported, how to report a vulnerability privately, and what you can
expect after you report one.

## Supported versions

Security fixes are applied to the latest release on the `main` branch. Older
releases are not actively patched, so please test against the most recent version
before reporting an issue.

| Version | Supported |
| ------- | --------- |
| Latest `main` / newest release | Yes |
| Older releases | No |

## Reporting a vulnerability

Please do not report security vulnerabilities through public GitHub issues,
discussions, or pull requests.

Use GitHub's private vulnerability reporting for this repository:

1. Go to the [Security tab](https://github.com/Tnsor-Labs/brokoli-jvm/security).
2. Click **Report a vulnerability**.
3. Fill in the advisory form with the details below.

If private reporting is unavailable to you, contact the maintainers through the
repository owner account at https://github.com/Tnsor-Labs and ask for a private
channel. Do not include exploit details in a public message.

### What to include

To help us reproduce and assess the issue quickly, please include:

- A description of the vulnerability and its potential impact.
- The affected version or commit, and the environment you tested in.
- Clear reproduction steps or a minimal proof of concept.
- Any relevant logs, stack traces, or configuration (redact secrets).
- Whether you are willing to be credited, and how you would like to be named.

## What to expect

- Acknowledgement: we aim to acknowledge reports within 3 business days.
- Assessment: we will confirm the issue, ask follow-up questions if needed, and
  share a rough severity assessment.
- Fix timeline: timelines depend on severity and complexity, but we aim to ship a
  fix or mitigation for confirmed high severity issues within 90 days.
- Updates: we will keep you informed of progress and let you know when a fix is
  released.
- Credit: we are happy to credit reporters in the advisory and release notes
  unless you prefer to stay anonymous.

Please give us a reasonable opportunity to address the issue before any public
disclosure.

## Normal bugs and questions

This policy is only for security vulnerabilities. For regular bugs, feature
requests, and usage questions, please use the public
[issue tracker](https://github.com/Tnsor-Labs/brokoli-jvm/issues) instead.
