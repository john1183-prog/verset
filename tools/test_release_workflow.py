import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]


class ReleaseWorkflowSecurityTest(unittest.TestCase):
    def test_secrets_are_not_interpolated_into_shell_scripts(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        lines = workflow.splitlines()
        run_blocks = []
        for index, line in enumerate(lines):
            if line.strip() == "run: |":
                indent = len(line) - len(line.lstrip())
                script_lines = []
                for candidate in lines[index + 1:]:
                    candidate_indent = len(candidate) - len(candidate.lstrip())
                    if candidate.strip() and candidate_indent <= indent:
                        break
                    script_lines.append(candidate)
                run_blocks.append("\n".join(script_lines))
            elif line.lstrip().startswith("run:"):
                self.assertNotIn("${{ secrets.", line)
        self.assertGreaterEqual(len(run_blocks), 2)
        for script in run_blocks:
            self.assertNotIn("${{ secrets.", script)
            self.assertNotIn("${{ runner.temp }}", script)

    def test_keystore_and_gradle_signing_secrets_use_step_environment(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        required = (
            "RELEASE_KEYSTORE_BASE64: ${{ secrets.RELEASE_KEYSTORE_BASE64 }}",
            "ORG_GRADLE_PROJECT_RELEASE_STORE_PASSWORD: ${{ secrets.RELEASE_STORE_PASSWORD }}",
            "ORG_GRADLE_PROJECT_RELEASE_KEY_ALIAS: ${{ secrets.RELEASE_KEY_ALIAS }}",
            "ORG_GRADLE_PROJECT_RELEASE_KEY_PASSWORD: ${{ secrets.RELEASE_KEY_PASSWORD }}",
            'printf \'%s\' "$RELEASE_KEYSTORE_BASE64" | base64 --decode',
            'gradle bundleRelease --stacktrace',
            '>> "$GITHUB_ENV"',
        )
        for fragment in required:
            with self.subTest(fragment=fragment):
                self.assertIn(fragment, workflow)

    def test_release_requires_semver_tag_and_exports_version_properties(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('if [ "${GITHUB_REF_TYPE:-}" != "tag" ]; then', workflow)
        self.assertIn('version_name="${GITHUB_REF_NAME#v}"', workflow)
        self.assertIn("ORG_GRADLE_PROJECT_APP_VERSION_NAME=%s", workflow)
        self.assertIn("ORG_GRADLE_PROJECT_APP_VERSION_CODE=%s", workflow)
        self.assertIn('findProperty("APP_VERSION_CODE")', gradle)
        self.assertIn('findProperty("APP_VERSION_NAME")', gradle)

    def test_release_workflow_does_not_pass_secrets_as_gradle_arguments(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertNotRegex(workflow, r"-PRELEASE_(?:STORE_PASSWORD|KEY_ALIAS|KEY_PASSWORD)=")


if __name__ == "__main__":
    unittest.main()
