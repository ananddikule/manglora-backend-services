pipeline {
    agent any
    options {
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        skipDefaultCheckout(true)
    }
    parameters {
        booleanParam(name: 'INTERNAL_ONLY', defaultValue: true,
            description: 'Use ClusterIP during initial owner setup. Otherwise expose the dev NodePort 30010.')
        booleanParam(name: 'DEV_TEST_OTP', defaultValue: true,
            description: 'Dev testing only. Accept a shared registration code without sending WhatsApp or email. Turn off before real signups.')
    }
    environment {
        DEPLOY_ENVIRONMENT = 'dev'
        KUBE_CONTEXT = 'janmeter'
        K8S_NAMESPACE = 'default'
        MANGLORA_COMPONENT = 'api'
        IMAGE_REPOSITORY = 'docker.io/ananddikule/manglora-service'
    }
    stages {
        stage('Checkout') {
            steps {
                checkout scm
                script {
                    def commit = sh(script: 'git rev-parse --short=8 HEAD', returnStdout: true).trim()
                    env.IMAGE = "${env.IMAGE_REPOSITORY}:${env.BUILD_NUMBER}-${commit}"
                    env.MANGLORA_OTP_TEST_MODE = params.DEV_TEST_OTP == false ? 'false' : 'true'
                    if (env.MANGLORA_OTP_TEST_MODE == 'true') {
                        echo 'WARNING: dev registration skips contact ownership checks. Use test accounts only.'
                    }
                }
            }
        }
        stage('Check tools') {
            steps {
                sh '''
                    set -eu
                    java -version
                    docker --version
                    curl --version
                    python3 k8s/tests/test_deployment.py
                '''
            }
        }
        stage('Prepare dev and check deployment') {
            steps {
                withCredentials([file(credentialsId: 'janmeter-kubeconfig', variable: 'KUBECONFIG')]) {
                    sh 'kubectl version --client'
                    script {
                        // Only a successful lookup with no result means the Secret is absent.
                        def existing = sh(returnStdout: true, script: '''
                            kubectl --context="$KUBE_CONTEXT" --namespace="$K8S_NAMESPACE" \
                                get secret manglora-secrets --ignore-not-found -o name
                        ''').trim()
                        if (!existing) {
                            withCredentials([
                                string(credentialsId: 'manglora-db-username', variable: 'MANGLORA_DB_USER'),
                                string(credentialsId: 'manglora-db-password', variable: 'MANGLORA_DB_PASSWORD')
                            ]) {
                                sh '''
                                    set +x
                                    set -eu
                                    : "${MANGLORA_DB_USER:?Empty manglora-db-username}"
                                    : "${MANGLORA_DB_PASSWORD:?Empty manglora-db-password}"
                                    # Generate dedicated keys once, independent of any agent settings.
                                    unset MANGLORA_JWT_SECRET MANGLORA_OTP_KEY
                                    export MANGLORA_DB_URL='jdbc:postgresql://192.168.0.105:5432/mangalora'
                                    bash k8s/setup-dev.sh
                                '''
                            }
                        }
                    }
                    sh 'bash k8s/deploy.sh check'
                }
            }
        }
        stage('Test') {
            steps {
                sh './gradlew --no-daemon --console=plain --max-workers=2 -PtestProgress clean test'
            }
            post { always { junit testResults: 'build/test-results/test/*.xml', allowEmptyResults: true } }
        }
        stage('Build and push image') {
            steps {
                withCredentials([usernamePassword(credentialsId: 'dockerhub-credentials',
                        usernameVariable: 'DOCKER_USER', passwordVariable: 'DOCKER_TOKEN')]) {
                    sh '''
                        set -eu
                        set +x
                        umask 077
                        DOCKER_CONFIG="$(mktemp -d)"
                        export DOCKER_CONFIG
                        trap 'rm -rf "$DOCKER_CONFIG"' EXIT
                        printf '%s' "$DOCKER_TOKEN" | docker login --username "$DOCKER_USER" --password-stdin
                        unset DOCKER_USER DOCKER_TOKEN
                        bash k8s/build-image.sh
                        docker push "$IMAGE"
                    '''
                }
            }
        }
        stage('Deploy and verify dev') {
            steps {
                withCredentials([file(credentialsId: 'janmeter-kubeconfig', variable: 'KUBECONFIG')]) {
                    sh 'bash k8s/deploy.sh deploy'
                }
            }
        }
    }
}
