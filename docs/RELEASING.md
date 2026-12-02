# Release a version

Run the local checks in the repository README, update the version in `package.json`, and describe the changes in `CHANGELOG.md`. Push the reviewed source to your release branch. When replacing an earlier source tree, review removed paths as well as added files. Uploading only new files through the GitHub web interface leaves old files in the branch.

From the repository's **Actions** tab, open **Publish Activity Lab** and choose **Run workflow**. Select the release branch. Leave **failed_tag** empty for a normal release.

The workflow builds the VSIX, publishes the installer and its SHA-256 checksum in GitHub Packages, then attaches the same files to a GitHub Release. It verifies both downloads. If an existing package is already linked to this repository, its Actions access must allow publication. The default workflow token needs write access to contents and packages.

You can also start a normal release with the GitHub CLI from your clone.

```sh
gh workflow run release.yml --ref main
```

To retire a known failed release, enter its exact older tag in **failed_tag** when you run the workflow. After verifying both new downloads, the workflow removes that older package version, release and tag. The other versions stay available.

If publication stops partway, rerun it at the same commit. It checks existing assets before continuing. For a different commit or different installer bytes, choose a new version.
