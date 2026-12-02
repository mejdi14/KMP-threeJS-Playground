config.experiments = config.experiments || {};
config.experiments.topLevelAwait = true;
config.resolve = config.resolve || {};
config.resolve.fullySpecified = false;
// Kotlin's require("three") and the addons' `import "three"` must resolve to the same file,
// or the bundle carries two copies of three (and instanceof checks across them fail).
config.resolve.alias = Object.assign({}, config.resolve.alias, {
    // the package exports map hides build/ paths, so locate it from the CommonJS entry (build/three.cjs)
    three$: require("path").join(require("path").dirname(require.resolve("three")), "three.module.js"),
});
