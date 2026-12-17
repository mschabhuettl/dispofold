# The shell of the steps with a key (CLEAN in scripts/release/check-key-jobs.py, issue #72): starts the step's script
# with bash in an environment of only the variables of ALLOWED, a fixed PATH and HOME of the account, as env -i with an
# allow list would, but without the values on a command line. Whatever an earlier step of the job wrote to
# $GITHUB_ENV (an exported function such as BASH_FUNC_gpg%%, GNUPGHOME, PYTHONPATH, TMPDIR, HOME) does not reach the
# step. Started as /usr/bin/python3 -I -S, without LD_*, GCONV_PATH and LOCPATH and with LC_ALL=C (see CLEAN): Python
# reads no PYTHON* variable and no module next to this file, and bash starts only after the environment is cleaned,
# so it imports no function. Files are another matter: a step that can change files of the job could change this
# one too.
# Tested by scripts/release/test-clean-env.sh.
# Usage (as the shell of a step): ... /usr/bin/python3 -I -S scripts/release/clean-env.py {0}
import os
import pwd
import sys

# what the steps with a key read: their keys, OWNER and NAME (the Flatpak repository), RUNNER_TEMP (the throwaway
# keys of a dry run), GITHUB_OUTPUT (the gate of the Flatpak job)
ALLOWED = ("UPDATE_SIGNING_KEY", "PACKAGES_GPG_KEY", "FLATPAK_GPG_KEY", "OWNER", "NAME", "RUNNER_TEMP", "GITHUB_OUTPUT")

if len(sys.argv) != 2:
    sys.exit("usage: clean-env.py <script of the step>")
env = {name: os.environ[name] for name in ALLOWED if name in os.environ}
env["PATH"] = "/usr/sbin:/usr/bin:/sbin:/bin"
env["HOME"] = pwd.getpwuid(os.getuid()).pw_dir
os.execve("/usr/bin/bash", ["/usr/bin/bash", "--noprofile", "--norc", "-e", "-o", "pipefail", sys.argv[1]], env)
