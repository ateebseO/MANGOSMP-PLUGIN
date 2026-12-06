# Build MangoPractice without installing anything on your PC

This project includes a GitHub Actions workflow. GitHub will install Java/Gradle in its own cloud runner and attempt the build.

## Steps
1. Sign in to GitHub and create a **new empty repository** named `MangoPractice`.
2. Extract this ZIP on your PC.
3. Open the extracted `MangoPractice` folder. Select everything INSIDE it (including the hidden `.github` folder) and upload those files/folders to the repository using **Add file → Upload files**.
4. Commit the upload to the `main` branch.
5. Open the repository's **Actions** tab and select **Build MangoPractice**.
6. When the run finishes, open the successful run and download the `MangoPractice-JAR` artifact.
7. Extract the downloaded artifact ZIP. It contains `MangoPractice.jar`.

If the workflow fails, open the failed run, copy the first red error section, and share it so the source/build can be corrected.

## Important
- A successful cloud build proves only that the source compiled and the JAR was packaged. It does **not** prove that the plugin works on a live Paper server.
- The project's `STATUS.md` lists features that are not implemented and tests that have not been run.
- Test on a separate Paper test server and make a full server backup before any live installation. Do not install an unverified build on the live MangoSMP server.
