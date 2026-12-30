/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{js,jsx,ts,tsx}'],
  theme: {
    extend: {
      colors: {
        lavender: {
          50: '#FAF8FF',
          100: '#F4F0FF',
          200: '#EAE2FE',
          300: '#D8CBFD',
          400: '#BEA6FA',
        },
        brand: {
          50: '#F5F3FF',
          100: '#EDE9FE',
          200: '#DDD6FE',
          300: '#C4B5FD',
          400: '#A78BFA',
          500: '#8B5CF6',
          600: '#7C3AED',
          700: '#6D28D9',
          800: '#5B21B6',
          900: '#4C1D95',
        },
        ink: {
          900: '#161129',
          800: '#251D40',
          700: '#3B3159',
          600: '#554A75',
          500: '#6F6490',
          400: '#9288AE',
        },
      },
      fontFamily: {
        sans: ['"Plus Jakarta Sans"', '"Inter"', 'system-ui', '-apple-system', 'sans-serif'],
      },
      boxShadow: {
        soft: '0 2px 12px rgba(91, 33, 182, 0.06)',
        card: '0 4px 20px rgba(91, 33, 182, 0.07), 0 1px 3px rgba(22, 17, 41, 0.04)',
        focus: '0 0 0 4px rgba(124, 58, 237, 0.14)',
        float: '0 12px 32px rgba(91, 33, 182, 0.12)',
      },
      borderRadius: {
        xl2: '1.25rem',
        xl3: '1.5rem',
      },
      keyframes: {
        'loop-pulse': {
          '0%, 100%': { opacity: '1', transform: 'scale(1)' },
          '50%': { opacity: '0.82', transform: 'scale(0.97)' },
        },
        'loop-dash': {
          '0%': { strokeDashoffset: '240' },
          '100%': { strokeDashoffset: '0' },
        },
        'gentle-float': {
          '0%, 100%': { transform: 'translateY(0px)' },
          '50%': { transform: 'translateY(-4px)' },
        },
        'fade-in': {
          '0%': { opacity: '0', transform: 'translateY(6px)' },
          '100%': { opacity: '1', transform: 'translateY(0)' },
        },
      },
      animation: {
        'loop-pulse': 'loop-pulse 2.6s ease-in-out infinite',
        'loop-dash': 'loop-dash 1.8s linear infinite',
        'gentle-float': 'gentle-float 4s ease-in-out infinite',
        'fade-in': 'fade-in 0.28s ease-out both',
      },
    },
  },
  plugins: [],
};
