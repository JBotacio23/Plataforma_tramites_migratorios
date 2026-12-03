import js from '@eslint/js';
import globals from 'globals';
import sonarjs from 'eslint-plugin-sonarjs';

// Regla no-unsafe-inner-html: el unico lugar autorizado para escribir HTML en el DOM es core/html.js (montar).
const sinInnerHtml = [
  'error',
  {
    selector: 'AssignmentExpression[left.property.name=/^(innerHTML|outerHTML)$/]',
    message:
      'No asignes innerHTML/outerHTML: usa montar(el, h`...`) de core/html.js (escapa los datos).',
  },
  {
    selector: 'CallExpression[callee.property.name=/^(insertAdjacentHTML|write|writeln)$/]',
    message: 'No insertes HTML sin escapar: usa montar(el, h`...`) de core/html.js.',
  },
];

export default [
  {
    ignores: ['node_modules/**', '../src/main/resources/static/**', 'dist/**', 'public/**'],
  },
  js.configs.recommended,
  {
    files: ['src/**/*.js'],
    languageOptions: { ecmaVersion: 2023, sourceType: 'module', globals: { ...globals.browser } },
    plugins: { sonarjs },
    rules: {
      // misma regla que Sonar S3776 (complejidad cognitiva maxima 15)
      'sonarjs/cognitive-complexity': ['error', 15],
      'no-eval': 'error',
      'no-implied-eval': 'error',
      'no-new-func': 'error',
      eqeqeq: ['error', 'always'],
      'no-var': 'error',
      'prefer-const': 'error',
      'no-restricted-syntax': sinInnerHtml,
    },
  },
  {
    files: ['src/js/core/html.js'],
    rules: { 'no-restricted-syntax': 'off' },
  },
  {
    files: ['*.config.js', 'scripts/**/*.mjs'],
    languageOptions: {
      ecmaVersion: 2023,
      sourceType: 'module',
      globals: { ...globals.node, ...globals.browser },
    },
  },
];
