export default {
    extends: ['stylelint-config-standard'],
    overrides: [
        {
            files: ['**/*.scss'],
            extends: ['stylelint-config-standard-scss'],
        },
    ],
    rules: {
        'selector-class-pattern': [
            '^[a-z][a-z0-9]*(?:-[a-z0-9]+)*(?:__[a-z0-9]+(?:-[a-z0-9]+)*)?(?:--[a-z0-9]+(?:-[a-z0-9]+)*)?$',
            { message: '클래스 이름은 kebab-case 또는 BEM 형식으로 작성하세요.' },
        ],
    },
};
