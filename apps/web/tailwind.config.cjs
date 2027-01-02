/** @type {import('tailwindcss').Config} */
module.exports = {
  darkMode: 'class',
  corePlugins: { preflight: false },
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      fontFamily: {
        sans: ['Inter', 'sans-serif'],
        mono: ['JetBrains Mono', 'monospace'],
      },
      colors: {
        bg: '#090d16',
        card: '#0f1623',
        cardHover: '#141d2e',
        borderSubtle: '#1e293b',
        accent: '#6366f1',
        accentBlue: '#3b82f6',
      },
    },
  },
  plugins: [],
};
