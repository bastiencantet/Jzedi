# Jzedi smoke fixture

Open this folder as its own project in Jzedi with Node.js available on your PATH. The fixture has no package dependencies.

1. Open Search Everywhere, type `quantity.test.mjs`, and open the result.
2. With the JavaScript language server ready, use Go to Definition on the `normalizeQuantity` call. The editor should open the definition in `quantity.mjs`. Find All References from the definition should show usages in the test file.
3. Select **Jzedi Smoke: Run Node Tests** from **Choose Task**. The terminal should report two passing tests, and the task name should appear in the toolbar.
4. Use the toolbar's Run button to rerun the task. Confirm that the terminal reports two passing tests again.

You can also run `node --test quantity.test.mjs` from this folder.
