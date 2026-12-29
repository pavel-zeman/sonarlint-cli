import eslintPrettier from "eslint-plugin-prettier";
import jsdoc from "eslint-plugin-jsdoc";
import tsEslint from "typescript-eslint";

export default [
  ...tsEslint.configs.stylisticTypeChecked,
  ...tsEslint.configs.strictTypeChecked,
  jsdoc.configs["flat/recommended-typescript"],
  {
    files: ["src/**/*.ts", "test/**/*.ts"],
    plugins: {
      prettier: eslintPrettier,
      jsdoc,
    },
    rules: {
      // Ignore unused variables that start with an underscore
      "@typescript-eslint/no-unused-vars": ["error", { argsIgnorePattern: "^_" }],
      // Allow numbers and boolean in string templates
      "@typescript-eslint/restrict-template-expressions": [
        "error",
        {
          allowAny: false,
          allowBoolean: true,
          allowNever: false,
          allowNullish: true,
          allowNumber: true,
          allowRegExp: false,
        },
      ],
      "prettier/prettier": "warn",
      // Allow single empty line after description and no other empty lines
      "jsdoc/tag-lines": [
        "warn",
        "any",
        {
          startLines: 1,
          applyToEndTag: false,
          tags: {
            any: {
              lines: "always",
              count: 0,
            },
          },
        },
      ],
    },
  },
  {
    // Ignore files because the VSCode extension complains, that they are not included in project service
    ignores: ["eslint.config.js"],
  },
  {
    // Configuration of language services needed for *TypeChecked rules
    languageOptions: {
      parserOptions: {
        projectService: true,
      },
    },
  },
];
