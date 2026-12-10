#include "runtime/math.hpp"
namespace runtime {
namespace {
Mat4 translation(Vec3 p){Mat4 m=Mat4::identity();m.at(0,3)=p.x;m.at(1,3)=p.y;m.at(2,3)=p.z;return m;}
Mat4 scaleMatrix(Vec3 s){Mat4 m=Mat4::identity();m.at(0,0)=s.x;m.at(1,1)=s.y;m.at(2,2)=s.z;return m;}
Mat4 rotateX(float a){Mat4 m=Mat4::identity();const float c=std::cos(a),s=std::sin(a);m.at(1,1)=c;m.at(1,2)=-s;m.at(2,1)=s;m.at(2,2)=c;return m;}
Mat4 rotateY(float a){Mat4 m=Mat4::identity();const float c=std::cos(a),s=std::sin(a);m.at(0,0)=c;m.at(0,2)=s;m.at(2,0)=-s;m.at(2,2)=c;return m;}
Mat4 rotateZ(float a){Mat4 m=Mat4::identity();const float c=std::cos(a),s=std::sin(a);m.at(0,0)=c;m.at(0,1)=-s;m.at(1,0)=s;m.at(1,1)=c;return m;}
}
Mat4 Transform3D::matrix()const noexcept{return translation(position)*rotateZ(rotationRadians.z)*rotateY(rotationRadians.y)*rotateX(rotationRadians.x)*scaleMatrix(scale);}
Mat4 Camera::projectionMatrix()const noexcept{Mat4 m{};if(aspectRatio<=0||nearPlane<=0||farPlane<=nearPlane||verticalFovRadians<=0||verticalFovRadians>=3.14159265f)return m;const float f=1.0f/std::tan(verticalFovRadians*0.5f);m.at(0,0)=f/aspectRatio;m.at(1,1)=f;m.at(2,2)=-farPlane/(farPlane-nearPlane);m.at(2,3)=-(farPlane*nearPlane)/(farPlane-nearPlane);m.at(3,2)=-1;return m;}
Mat4 Camera::viewMatrix(const Transform3D&t)const noexcept{return rotateX(-t.rotationRadians.x)*rotateY(-t.rotationRadians.y)*rotateZ(-t.rotationRadians.z)*translation(t.position*-1.0f);}
}
