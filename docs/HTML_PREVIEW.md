# SA4C HTML preview

SA4C can preview local `.html` and `.htm` files from its private workspace.

- In Workspace, open an HTML file and tap the Preview icon. The current editor content is saved first.
- From the terminal, run `sa4c-html ./index.html` or `sa4c-html /sa4c-home/index.html`.
- Preview is limited to files inside SA4C's private home or installed distro directories.
- Documents are limited to 2 MiB.
- JavaScript, file access, content-provider access, and network requests are disabled in the preview WebView by default. Inline HTML and CSS render normally.
- This is a preview surface, not a full browser or a web-server replacement.
